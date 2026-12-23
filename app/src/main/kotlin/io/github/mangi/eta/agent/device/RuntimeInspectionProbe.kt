package io.github.mangi.eta.agent.device

import android.content.Context
import io.github.mangi.eta.R
import io.github.mangi.eta.core.AndroidAgentLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject

internal sealed interface RuntimeInspectionStatus {
    data object Idle : RuntimeInspectionStatus
    data object Checking : RuntimeInspectionStatus
    data object RootRequired : RuntimeInspectionStatus
    data class Ready(val version: String?) : RuntimeInspectionStatus
    data class Failed(val message: String) : RuntimeInspectionStatus
}

/**
 * 设置页的透视连接自检。Root 只读取现有状态，不调用 request/refresh，避免此功能触发授权弹窗。
 * 所有 Root 进程与 ART 自检都在注入的 IO scope 中执行，Checking 状态同时承担重复点击去重。
 */
internal class RuntimeInspectionProbe internal constructor(
    private val scope: CoroutineScope,
    private val rootAvailable: () -> Boolean,
    private val connectionCheck: () -> RuntimeInspectionStatus,
) {
    private val mutableStatus = MutableStateFlow<RuntimeInspectionStatus>(RuntimeInspectionStatus.Idle)
    val status: StateFlow<RuntimeInspectionStatus> = mutableStatus.asStateFlow()

    /** @return true 表示已启动新检查；检查中或无 Root 时不会启动第二个进程。 */
    @Synchronized
    fun probe(): Boolean {
        if (mutableStatus.value is RuntimeInspectionStatus.Checking) return false
        if (!rootAvailable()) {
            mutableStatus.value = RuntimeInspectionStatus.RootRequired
            return false
        }
        mutableStatus.value = RuntimeInspectionStatus.Checking
        scope.launch {
            mutableStatus.value = try {
                connectionCheck()
            } catch (failure: Exception) {
                RuntimeInspectionStatus.Failed(
                    failure.message?.takeIf(String::isNotBlank) ?: failure.javaClass.simpleName,
                )
            }
        }
        return true
    }

    companion object {
        @Volatile
        private var sharedInstance: RuntimeInspectionProbe? = null

        /** 页面重建也复用同一状态机，避免旧检查未完成时又启动第二个 Root 进程。 */
        fun shared(context: Context): RuntimeInspectionProbe = sharedInstance ?: synchronized(this) {
            sharedInstance ?: create(context.applicationContext).also { sharedInstance = it }
        }

        private fun create(appContext: Context): RuntimeInspectionProbe = RuntimeInspectionProbe(
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
            rootAvailable = { RootAccess.isGranted },
            connectionCheck = {
                BoundedRootCommandExecutor(AndroidAgentLogger).use { executor ->
                    val controller = RuntimeInspectController(appContext, executor)
                    runRuntimeInspectionConnectionCheck(
                        packageName = appContext.packageName,
                        failureMessage = appContext.getString(
                            R.string.settings_runtime_inspect_check_failed,
                        ),
                        execute = controller::execute,
                    )
                }
            },
        )
    }
}

/** 先验证组件与引擎存在，再以 Eta 自身进程完成 ART 自校准；状态失败时不继续自校准。 */
internal fun runRuntimeInspectionConnectionCheck(
    packageName: String,
    failureMessage: String,
    execute: (JSONObject) -> String,
): RuntimeInspectionStatus {
    val status = execute(JSONObject().put("action", "status"))
    if (RuntimeInspectionProbeResults.isRootRequired(status)) {
        return RuntimeInspectionStatus.RootRequired
    }
    if (!RuntimeInspectionProbeResults.isSuccessful(status)) {
        return RuntimeInspectionStatus.Failed(
            RuntimeInspectionProbeResults.failureMessage(status, failureMessage),
        )
    }

    val selfCheck = execute(
        JSONObject()
            .put("action", "selfcheck")
            .put("package_name", packageName),
    )
    if (RuntimeInspectionProbeResults.isRootRequired(selfCheck)) {
        return RuntimeInspectionStatus.RootRequired
    }
    if (RuntimeInspectionProbeResults.isSuccessful(selfCheck) &&
        RuntimeInspectionProbeResults.selfCheckPassed(selfCheck)
    ) {
        return RuntimeInspectionStatus.Ready(RuntimeInspectionProbeResults.version(status))
    }
    return RuntimeInspectionStatus.Failed(
        RuntimeInspectionProbeResults.failureMessage(selfCheck, failureMessage),
    )
}

internal object RuntimeInspectionProbeResults {
    private val ROOT_CODES = setOf("ROOT_REQUIRED", "ROOT_UNAVAILABLE")

    fun isSuccessful(raw: String): Boolean = parse(raw)?.optBoolean("ok", false) == true

    fun selfCheckPassed(raw: String): Boolean =
        parse(raw)?.optJSONObject("data")?.optBoolean("passed", false) == true

    fun version(raw: String): String? = parse(raw)?.optJSONObject("data")
        ?.optString("version")?.trim()?.takeIf(String::isNotEmpty)

    fun isRootRequired(raw: String): Boolean =
        parse(raw)?.let { errorCode(it) in ROOT_CODES } == true

    /** 同时兼容控制器顶层 code/message 与原组件 error 对象，并列出未通过的检查项。 */
    fun failureMessage(raw: String, fallback: String): String {
        val response = parse(raw) ?: return fallback
        val error = response.optJSONObject("error")
        val primary = sequenceOf(
            error?.optString("message"),
            response.optString("message"),
        ).map { it.orEmpty().trim() }.firstOrNull(String::isNotEmpty) ?: fallback
        val detail = sequenceOf(
            error?.optString("detail"),
            response.optString("detail"),
        ).map { it.orEmpty().trim() }.firstOrNull(String::isNotEmpty)
        val failedChecks = response.optJSONObject("data")?.optJSONArray("checks")?.let { checks ->
            (0 until checks.length()).mapNotNull { index ->
                val check = checks.optJSONObject(index) ?: return@mapNotNull null
                if (check.optBoolean("ok", false)) return@mapNotNull null
                val name = check.optString("name").trim()
                val checkDetail = check.optString("detail").trim()
                when {
                    name.isNotEmpty() && checkDetail.isNotEmpty() -> "$name: $checkDetail"
                    checkDetail.isNotEmpty() -> checkDetail
                    name.isNotEmpty() -> name
                    else -> null
                }
            }.take(MAX_FAILED_CHECKS).joinToString("\n").takeIf(String::isNotBlank)
        }
        return listOfNotNull(primary, detail, failedChecks)
            .distinct()
            .joinToString("\n")
            .take(MAX_FAILURE_CHARS)
    }

    private fun parse(raw: String): JSONObject? = runCatching { JSONObject(raw) }.getOrNull()

    private fun errorCode(response: JSONObject): String = sequenceOf(
        response.optString("code"),
        response.optJSONObject("error")?.optString("code"),
    ).map { it.orEmpty().trim() }.firstOrNull(String::isNotEmpty).orEmpty()

    private const val MAX_FAILED_CHECKS = 6
    private const val MAX_FAILURE_CHARS = 1_200
}
