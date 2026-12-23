package io.github.mangi.eta.agent.device

import android.content.Context
import android.os.Build
import android.os.Process
import io.github.mangi.eta.agent.inspect.AppInspectCalibrationProbe
import io.github.mangi.eta.config.Prefs
import java.io.File
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

/**
 * 应用运行时透视：驱动随包 libeta_inspect.so（原生 PIE 可执行文件，非 JNI）。
 *
 * 协议仿 Eta Flat 的 app_inspect：
 *  - 校准：stdin 送入 {"mode":"calibrate","pid":<本进程>}，回 {"ok":true,"profile":{...}}；
 *    profile 缓存到 cacheDir/app_inspect_profile.json，按 fingerprint + boot_id 失效。
 *  - 透视：stdin 送入 {"mode":<action>,"pid":<目标>,"display_id","allow_secure","redact_sensitive","profile",...}，
 *    直接回传 native 的 JSON（对象字段经敏感键脱敏）。
 *
 * 只读、零注入：所有进程解析与内存读取都在 native 内完成，命令不拼接模型输入。
 */
internal class RuntimeInspectController internal constructor(
    private val context: Context,
    private val root: BoundedRootCommandExecutor,
    private val advancedProvider: () -> Boolean = { Prefs.runtimeInspectAdvanced(Prefs.localAgentPreferences()) },
) {
    fun execute(args: JSONObject): String {
        val action = args.optString("action").trim().lowercase(Locale.ROOT)
        return when (action) {
            "", "<empty>" -> failure("INVALID_ARGUMENT", "缺少必填参数 action")
            "status" -> status()
            "selfcheck" -> selfcheck()
            else -> inspect(action, args)
        }
    }

    // ── 组件状态 / 自检（供设置页探测，不进入模型工具表） ──────────────────────

    private fun status(): String {
        val binary = findBinary()
        val profile = readCachedProfile()
        val data = JSONObject()
            .put("binary", binary != null)
            .put("version", VERSION)
            .put("calibrated", profile != null)
            .put("profile_valid", profile != null)
        if (binary == null) return failure("BINARY_MISSING", "未找到原生透视引擎 libeta_inspect.so").toString()
        return JSONObject().put("ok", true).put("action", "status").put("data", data).toString()
    }

    private fun selfcheck(): String {
        if (findBinary() == null) return failure("BINARY_MISSING", "未找到原生透视引擎 libeta_inspect.so").toString()
        val outcome = ensureProfile(forceRecalibrate = true)
        val data = JSONObject().put("version", VERSION)
        return if (outcome != null) {
            data.put("passed", true).put("profile_cached", true)
            JSONObject().put("ok", true).put("action", "selfcheck").put("data", data).toString()
        } else {
            data.put("passed", false)
            JSONObject().put("ok", false)
                .put("code", lastCalibrationError.firstOrNull() ?: "CALIBRATION_FAILED")
                .put("message", lastCalibrationError.getOrNull(1) ?: "ART 运行时自校准失败")
                .put("data", data).toString()
        }
    }

    // ── 透视主流程 ────────────────────────────────────────────────────────────

    private fun inspect(action: String, args: JSONObject): String {
        if (action !in ALL_ACTIONS) return failure("INVALID_ARGUMENT", "不支持的透视动作：$action")
        val advanced = advancedProvider()
        if (action in ADVANCED_ACTIONS && !advanced) {
            return failure("ADVANCED_REQUIRED", "动作为 $action 需要高级档：设置 → 工具 → 应用运行时透视 → 高级")
        }
        val binary = findBinary() ?: return failure(
            "BINARY_MISSING",
            "未找到原生透视引擎 libeta_inspect.so；请确认安装的是完整 Release / Coexist APK",
        )

        var packageName = args.optString("package_name").trim()
        val displayId = if (args.has("display_id")) args.optInt("display_id", -1) else -1
        if (packageName.isNotEmpty() && !validTarget(packageName)) {
            return failure("INVALID_ARGUMENT", "package_name 格式无效：$packageName")
        }
        if (packageName.isEmpty()) {
            packageName = detectForegroundPackage() ?: return failure(
                "FOREGROUND_APP_UNKNOWN",
                "未能识别前台应用包名，请显式传 package_name",
            )
        }
        val pid = resolvePid(packageName)
            ?: return failure("PROCESS_NOT_RUNNING", "目标应用 $packageName 当前未运行或未取得 PID")

        val profile = ensureProfile(forceRecalibrate = false)
            ?: return failure(
                lastCalibrationError.firstOrNull() ?: "CALIBRATION_FAILED",
                lastCalibrationError.getOrNull(1) ?: "ART 运行时自校准失败，无法读取目标进程",
            )

        val request = JSONObject()
            .put("mode", action)
            .put("pid", pid)
            .put("display_id", displayId)
            .put("allow_secure", false)
            .put("redact_sensitive", true)
            .put("profile", profile)

        args.optString("target_ref").trim().takeIf { it.isNotEmpty() }?.let { raw ->
            request.put("target_ref", normalizeRef(raw) ?: return failure("INVALID_ARGUMENT", "target_ref 需为十六进制对象引用，如 0x12c04800"))
        }
        args.optString("class_query").trim().takeIf { it.isNotEmpty() }?.let { request.put("class_query", it) }
        args.optString("query").trim().takeIf { it.isNotEmpty() }?.let { request.put("query", it) }
        if (action == "find_instances" && request.optString("class_query").isEmpty()) {
            return failure("INVALID_ARGUMENT", "action=find_instances 需要非空 class_query")
        }
        if (args.has("include_gone")) request.put("include_gone", args.optBoolean("include_gone", false))
        request.put("offset", args.optInt("offset", 0).coerceIn(0, 10_000))
        request.put("limit", args.optInt("limit", 20).coerceIn(1, 50))
        request.put("max_depth", args.optInt("max_depth", 2).coerceIn(1, 4))
        request.put("max_nodes", args.optInt("max_nodes", 120).coerceIn(1, 300))

        val result = root.execute(
            command = buildCommand(binary),
            timeoutMillis = INSPECT_TIMEOUT_MS,
            maxOutputBytes = MAX_OUTPUT_BYTES,
            input = (request.toString() + "\n").toByteArray(Charsets.UTF_8),
        )
        if (!result.ok) {
            val code = when {
                result.errorCode.isNotBlank() -> result.errorCode
                result.timedOut -> "TIMEOUT"
                else -> "INSPECT_EXEC_FAILED"
            }
            val message = when (code) {
                "ROOT_REQUIRED", "ROOT_UNAVAILABLE" -> "此操作需要可用的 Root 授权"
                "TIMEOUT" -> "运行时透视请求超时（${INSPECT_TIMEOUT_MS}ms）"
                else -> "运行时透视组件执行失败（exit=${result.exitCode}）" + stderrSnippet(result.stderr)
            }
            return failure(code, message)
        }
        val payload = result.stdout.lineSequence().map { it.trim() }
            .lastOrNull { it.startsWith("{") && it.endsWith("}") }
            ?: return failure("INSPECT_PARSE_ERROR", "透视引擎未返回 JSON" + stderrSnippet(result.stderr))
        val response = runCatching { JSONObject(payload) }.getOrNull()
            ?: return failure("INSPECT_PARSE_ERROR", "透视引擎返回了无法解析的 JSON")
        if (!response.optBoolean("ok", false)) {
            return response.toString()
        }
        response.put("package_name", packageName)
        response.put("tier", if (advanced) "advanced" else "standard")
        if (result.truncated) response.put("output_truncated", true)
        val redacted = JSONObject(response.toString())
        redact(redacted)
        return redacted.toString()
    }

    // ── 校准档案 ──────────────────────────────────────────────────────────────

    private val lastCalibrationError = arrayListOf<String>()

    private fun ensureProfile(forceRecalibrate: Boolean): JSONObject? {
        if (!forceRecalibrate) readCachedProfile()?.let { return it }
        lastCalibrationError.clear()
        val binary = findBinary() ?: run {
            lastCalibrationError.addAll(listOf("BINARY_MISSING", "未找到原生透视引擎 libeta_inspect.so"))
            return null
        }
        // 让锚点对象在校准期间存活于本进程堆内。
        val probe = AppInspectCalibrationProbe(context)
        val request = JSONObject().put("mode", "calibrate").put("pid", Process.myPid())
        val result = root.execute(
            command = buildCommand(binary),
            timeoutMillis = CALIBRATE_TIMEOUT_MS,
            maxOutputBytes = MAX_OUTPUT_BYTES,
            input = (request.toString() + "\n").toByteArray(Charsets.UTF_8),
        )
        if (!result.ok) {
            lastCalibrationError.addAll(listOf(
                if (result.errorCode.isNotBlank()) result.errorCode else "CALIBRATION_FAILED",
                "自校准命令执行失败（exit=${result.exitCode}）" + stderrSnippet(result.stderr),
            ))
            return null
        }
        val payload = result.stdout.lineSequence().map { it.trim() }
            .lastOrNull { it.startsWith("{") && it.endsWith("}") }
            ?: run {
                lastCalibrationError.addAll(listOf("CALIBRATION_PARSE_ERROR", "自校准未返回 JSON"))
                return null
            }
        val response = runCatching { JSONObject(payload) }.getOrNull()
            ?: run {
                lastCalibrationError.addAll(listOf("CALIBRATION_PARSE_ERROR", "自校准返回的 JSON 无法解析"))
                return null
            }
        if (!response.optBoolean("ok", false)) {
            lastCalibrationError.addAll(listOf(
                response.optString("code", "CALIBRATION_FAILED"),
                response.optString("message", "自校准失败"),
            ))
            return null
        }
        val profile = response.optJSONObject("profile")
            ?: run {
                lastCalibrationError.addAll(listOf("CALIBRATION_EMPTY", "自校准结果缺少 profile 对象"))
                return null
            }
        runCatching { writeProfileCache(profile) }
        // 保持锚点对象存活到本函数返回之后，避免 R8 提前回收。
        if (probe.probeClassName.isEmpty()) return null
        return profile
    }

    private fun profileFile(): File = File(context.cacheDir, PROFILE_FILE_NAME)

    private fun readCachedProfile(): JSONObject? {
        val file = profileFile()
        if (!file.isFile) return null
        val cached = runCatching { JSONObject(file.readText(Charsets.UTF_8)) }.getOrNull() ?: return null
        if (cached.optInt("profile_version", 1) != PROFILE_VERSION) return null
        if (!cached.optString("fingerprint").equals(Build.FINGERPRINT, ignoreCase = false)) return null
        val bootId = bootId()
        if (bootId.isNotEmpty() && cached.optString("boot_id").isNotEmpty() && cached.optString("boot_id") != bootId) return null
        val profile = cached.optJSONObject("profile") ?: return null
        if (profile.optString("wmg_class_addr").isBlank()) return null
        return profile
    }

    private fun writeProfileCache(profile: JSONObject) {
        val wrapper = JSONObject()
            .put("profile_version", PROFILE_VERSION)
            .put("fingerprint", Build.FINGERPRINT)
            .put("boot_id", bootId())
            .put("profile", profile)
        profileFile().writeText(wrapper.toString(), Charsets.UTF_8)
    }

    private fun bootId(): String = runCatching {
        File("/proc/sys/kernel/random/boot_id").readText(Charsets.UTF_8).trim()
    }.getOrDefault("")

    // ── 目标解析 ──────────────────────────────────────────────────────────────

    private fun detectForegroundPackage(): String? {
        val window = root.execute("dumpsys window displays", 3000, 131_072, null)
        if (window.ok) {
            FOCUS_WINDOW.find(window.stdout)?.groupValues?.getOrNull(1)?.let { if (it.isNotBlank()) return it }
            FOCUS_APP.find(window.stdout)?.groupValues?.getOrNull(1)?.let { if (it.isNotBlank()) return it }
        }
        val activity = root.execute("dumpsys activity activities", 3000, 131_072, null)
        if (activity.ok) {
            TOP_ACTIVITY.find(activity.stdout)?.groupValues?.getOrNull(1)?.let { if (it.isNotBlank()) return it }
        }
        return null
    }

    private fun resolvePid(packageName: String): Int? {
        val byPidof = root.execute("pidof -s ${DeviceToolContract.quote(packageName)}", 2_000, 4_096, null)
        if (byPidof.ok) {
            byPidof.stdout.trim().split(Regex("\\s+"))
                .firstNotNullOfOrNull { it.toIntOrNull()?.takeIf { pid -> pid > 0 } }
                ?.let { return it }
        }
        val ps = root.execute("ps -A -o PID,ARGS", 2_000, 131_072, null)
        if (ps.ok) {
            for (line in ps.stdout.lineSequence()) {
                val parts = line.trim().split(Regex("\\s+"), limit = 2)
                if (parts.size < 2) continue
                val pid = parts[0].toIntOrNull() ?: continue
                val name = parts[1].trim()
                if (name == packageName || name.endsWith(":$packageName") || name.substringAfterLast('/') == packageName) {
                    return pid
                }
            }
        }
        return null
    }

    private fun validTarget(value: String): Boolean {
        if (value.length > 255) return false
        val pkg = value.substringBefore(':')
        val process = value.substringAfter(':', "")
        val base = pkg.isNotEmpty() && PKG_NAME.matches(pkg)
        if (!value.contains(':')) return base
        return base && process.isNotEmpty() && PROCESS_NAME.matches(process)
    }

    // ── 敏感字段脱敏（对齐 Eta Flat 的 cf0 敏感键集） ───────────────────────────

    private fun redact(node: Any?, depth: Int = 0) {
        if (depth > 32) return
        when (node) {
            is JSONObject -> {
                val keys = node.keys().asSequence().toList()
                for (key in keys) {
                    if (key.lowercase(Locale.ROOT) in SENSITIVE_KEYS) {
                        node.put(key, REDACTED)
                    } else {
                        redact(node.opt(key), depth + 1)
                    }
                }
            }
            is JSONArray -> {
                for (index in 0 until node.length()) redact(node.opt(index), depth + 1)
            }
        }
    }

    // ── 工具命令 / 杂项 ────────────────────────────────────────────────────────

    private fun buildCommand(binary: File): String {
        val src = DeviceToolContract.quote(binary.absolutePath)
        return "mkdir -p $STAGING_DIR && cp $src $STAGING_BINARY && chmod 700 $STAGING_BINARY && exec $STAGING_BINARY"
    }

    private fun findBinary(): File? {
        val dir = context.applicationInfo.nativeLibraryDir ?: return null
        return File(dir, BINARY_NAME).takeIf { it.isFile && it.canExecute() }
    }

    private fun normalizeRef(raw: String): String? {
        val value = raw.trim()
        if (value.length !in 3..32 || !value.startsWith("0x", ignoreCase = true)) return null
        return value.takeIf { it.substring(2).all { c -> c in '0'..'9' || c in 'a'..'f' || c in 'A'..'F' } }
    }

    private fun stderrSnippet(stderr: String): String {
        val text = stderr.lineSequence().map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("ETA_ROOT_") }.toList()
            .joinToString(" ").takeLast(400)
        return if (text.isBlank()) "" else "：$text"
    }

    private fun failure(code: String, message: String): String =
        DeviceToolContract.failure(code, message).toString()

    internal companion object {
        const val BINARY_NAME = "libeta_inspect.so"
        const val VERSION = "eta-inspect/1.0"
        const val STAGING_DIR = "/data/local/tmp/eta/runtime-inspect"
        const val STAGING_BINARY = "$STAGING_DIR/eta_inspect"
        const val PROFILE_FILE_NAME = "app_inspect_profile.json"
        const val PROFILE_VERSION = 2
        const val CALIBRATE_TIMEOUT_MS = 9_000L
        const val INSPECT_TIMEOUT_MS = 8_000L
        const val MAX_OUTPUT_BYTES = 262_144

        val ALL_ACTIONS = setOf("view_tree", "extract_list", "inspect_object", "find_instances")
        val ADVANCED_ACTIONS = setOf("inspect_object", "find_instances")

        private const val REDACTED = "[REDACTED]"
        private val PKG_NAME = Regex("[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+")
        private val PROCESS_NAME = Regex("[A-Za-z0-9_.]+")
        private val FOCUS_WINDOW = Regex("mCurrentFocus=Window\\{[^}]*\\s([A-Za-z0-9_.]+)/")
        private val FOCUS_APP = Regex("mFocusedApp=.*?\\s([A-Za-z0-9_.]+)/")
        private val TOP_ACTIVITY = Regex("topResumedActivity=ActivityRecord\\{[^}]*\\s([A-Za-z0-9_.]+)/")

        private val SENSITIVE_KEYS = setOf(
            "password", "passwd", "pwd", "token", "access_token", "refresh_token", "cookie",
            "secret", "authorization", "auth_header", "session_id", "sessionid", "private_key",
            "credential", "access_key", "secret_key", "api_key", "apikey", "id_card", "bank_card",
            "cvv", "pin_code", "passcode", "passphrase", "pincode",
        )
    }
}
