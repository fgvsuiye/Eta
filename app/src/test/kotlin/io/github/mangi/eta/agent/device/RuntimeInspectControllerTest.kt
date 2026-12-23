package io.github.mangi.eta.agent.device

import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RuntimeInspectControllerTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun statusUsesFixedRootCommandAndNdjsonStdin() {
        val binary = nativeBinary()
        val harness = Harness(binary)
        harness.response = success(JSONObject().put("component", "artseek"))

        val output = harness.execute(
            JSONObject()
                .put("action", "status")
                .put("timeout_ms", 99_999),
        )

        assertTrue(output.getBoolean("ok"))
        assertEquals("status", output.getString("action"))
        assertEquals("artseek", output.getJSONObject("data").getString("component"))
        val call = harness.calls.single()
        assertEquals(30_000L, call.timeoutMillis)
        assertEquals(2 * 1024 * 1024, call.maxOutputBytes)
        assertEquals(
            "mkdir -p /data/local/tmp/eta/runtime-inspect && " +
                "cp ${DeviceToolContract.quote(binary.absolutePath)} " +
                "/data/local/tmp/eta/runtime-inspect/artseek && " +
                "chmod 700 /data/local/tmp/eta/runtime-inspect/artseek && " +
                "exec /data/local/tmp/eta/runtime-inspect/artseek " +
                "--cache-dir /data/local/tmp/eta/runtime-inspect/cache",
            call.command,
        )
        assertTrue(call.input.toString(Charsets.UTF_8).endsWith("\n"))
        val request = harness.requests.single()
        assertEquals("eta_runtime_inspect", request.getString("id"))
        assertEquals("ping", request.getString("op"))
        assertFalse(request.has("pkg"))
        assertEquals(0, request.getJSONObject("params").length())
    }

    @Test
    fun targetAndDumpParametersAreTranslatedWithoutEnteringShellCommand() {
        val harness = Harness(nativeBinary())

        harness.execute(
            JSONObject()
                .put("action", "dumpobj")
                .put("package_name", "example.app")
                .put("pid", 42)
                .put("addr", "0xAb12")
                .put("depth", 99)
                .put("schema_only", true)
                .put("expand_collections", true)
                .put("max_array_items", 9_999)
                .put("expected_class", "example.Session")
                .put("freeze", true)
                .put("madvise", false)
                .put("timeout_ms", 1),
        )

        val call = harness.calls.single()
        assertEquals(1_000L, call.timeoutMillis)
        assertFalse(call.command.contains("example.app"))
        assertFalse(call.command.contains("0xAb12"))
        val request = harness.requests.single()
        assertEquals("dumpobj", request.getString("op"))
        assertEquals("example.app", request.getString("pkg"))
        assertEquals(42, request.getInt("pid"))
        assertTrue(request.getBoolean("freeze"))
        assertFalse(request.getBoolean("madvise"))
        val params = request.getJSONObject("params")
        assertEquals("0xAb12", params.getString("addr"))
        assertEquals(4, params.getInt("depth"))
        assertTrue(params.getBoolean("schemaOnly"))
        assertTrue(params.getBoolean("expandCollections"))
        assertEquals(512, params.getInt("maxArrayItems"))
        assertEquals("example.Session", params.getString("expectedClass"))
    }

    @Test
    fun everyActionUsesTheNativeProtocolFieldNamesAndBounds() {
        val harness = Harness(nativeBinary())
        fun call(action: String, configure: JSONObject.() -> Unit = {}) {
            harness.execute(
                JSONObject().put("action", action).put("package_name", "example.app").apply(configure),
            )
        }

        call("selfcheck") { put("auto_recalibrate", false) }
        call("tree") {
            put("focused", true)
            put("root_addr", "0x1234")
            put("max_depth", 0)
        }
        call("instances") {
            put("type", "*Session")
            put("limit", 9_999)
            put("include_subclasses", true)
        }
        call("strsearch") {
            put("needle", "needle'$(id)")
            put("limit", 0)
            put("preview", true)
        }
        call("whorefs") {
            put("addr", "0x1234")
            put("limit", 9_999)
        }
        call("query") {
            put("spec", JSONObject().put("root", JSONObject().put("kind", "activity")))
        }
        call("roots")
        harness.execute(JSONObject().put("action", "calibrate"))

        val requests = harness.requests
        assertEquals(false, requests[0].getJSONObject("params").getBoolean("autoRecalibrate"))
        assertEquals(true, requests[1].getJSONObject("params").getBoolean("onlyFocused"))
        assertEquals("0x1234", requests[1].getJSONObject("params").getString("rootAddr"))
        assertEquals(1, requests[1].getJSONObject("params").getInt("maxDepth"))
        assertEquals(16, RuntimeInspectController.DEFAULT_TREE_DEPTH)
        assertEquals(32, RuntimeInspectController.MAX_TREE_DEPTH)
        assertEquals("*Session", requests[2].getJSONObject("params").getString("type"))
        assertEquals(512, requests[2].getJSONObject("params").getInt("limit"))
        assertTrue(requests[2].getJSONObject("params").getBoolean("includeSubclasses"))
        assertEquals("needle'$(id)", requests[3].getJSONObject("params").getString("needle"))
        assertEquals(1, requests[3].getJSONObject("params").getInt("limit"))
        assertTrue(requests[3].getJSONObject("params").getBoolean("includeOwnerPreview"))
        assertEquals("0x1234", requests[4].getJSONObject("params").getString("addr"))
        assertEquals(512, requests[4].getJSONObject("params").getInt("limit"))
        assertEquals("activity", requests[5].getJSONObject("params").getJSONObject("root").getString("kind"))
        assertEquals(0, requests[5].getJSONObject("params").getJSONArray("steps").length())
        assertFalse(requests[5].getJSONObject("params").getBoolean("collection"))
        assertEquals(0, requests[6].getJSONObject("params").length())
        assertEquals("calibrate", requests[7].getString("op"))
        assertFalse(requests[7].has("pkg"))
        assertTrue(harness.calls.none { it.command.contains("needle") || it.command.contains("0x1234") })
    }

    @Test
    fun selfcheckRecoversOnlyTheVerifiedRawStringScanFalseNegative() {
        val harness = Harness(nativeBinary())
        harness.response = success(selfCheckData())

        val result = harness.execute(
            JSONObject().put("action", "selfcheck").put("package_name", "example.app"),
        )

        val data = result.getJSONObject("data")
        assertFalse(data.getBoolean("rawPassed"))
        assertTrue(data.getBoolean("passed"))
        val checks = data.getJSONArray("checks")
        val mirror = (0 until checks.length())
            .map(checks::getJSONObject)
            .single { it.getString("name") == "mirror_string_encoding" }
        assertTrue(mirror.getBoolean("ok"))
        assertTrue(mirror.getString("detail").contains("compressed_ref"))
        val recovered = data.getJSONArray("recovered_false_negatives").getJSONObject(0)
        assertEquals("java.lang.String not found in heap", recovered.getString("original_detail"))
        assertTrue(recovered.getString("proof").endsWith("-> java.lang.String"))
    }

    @Test
    fun selfcheckDoesNotHideAnyOtherFailure() {
        val harness = Harness(nativeBinary())
        harness.response = success(selfCheckData().apply {
            val checks = getJSONArray("checks")
            (0 until checks.length()).map(checks::getJSONObject)
                .single { it.getString("name") == "artfield_layout" }
                .put("ok", false).put("detail", "ifields_ invalid")
        })

        val result = harness.execute(
            JSONObject().put("action", "selfcheck").put("package_name", "example.app"),
        )

        val data = result.getJSONObject("data")
        assertFalse(data.getBoolean("rawPassed"))
        assertFalse(data.getBoolean("passed"))
        assertFalse(data.has("recovered_false_negatives"))
        val checks = data.getJSONArray("checks")
        val mirror = (0 until checks.length()).map(checks::getJSONObject)
            .single { it.getString("name") == "mirror_string_encoding" }
        assertFalse(mirror.getBoolean("ok"))
    }

    @Test
    fun malformedArgumentsFailBeforeRootExecution() {
        val harness = Harness(nativeBinary())
        val invalid = listOf(
            JSONObject(),
            JSONObject().put("action", "unknown"),
            JSONObject().put("action", "roots"),
            JSONObject().put("action", "roots").put("package_name", "bad;id"),
            JSONObject().put("action", "roots").put("pid", 0),
            JSONObject().put("action", "instances").put("package_name", "example.app"),
            JSONObject().put("action", "strsearch").put("package_name", "example.app"),
            JSONObject().put("action", "dumpobj").put("package_name", "example.app").put("addr", "1234"),
            JSONObject().put("action", "whorefs").put("package_name", "example.app").put("addr", "0xNOT_HEX"),
            JSONObject().put("action", "query").put("package_name", "example.app").put("spec", "{}"),
        )

        invalid.forEach { args ->
            val result = harness.execute(args)
            assertEquals(args.toString(), "INVALID_ARGUMENT", result.getString("code"))
        }
        assertTrue(harness.calls.isEmpty())
    }

    @Test
    fun missingBinaryAndRootFailuresHaveStableErrorCodes() {
        val unavailable = Harness(binary = null)
        assertEquals(
            "RUNTIME_INSPECT_UNAVAILABLE",
            unavailable.execute(JSONObject().put("action", "status")).getString("code"),
        )
        assertTrue(unavailable.calls.isEmpty())

        val rootDenied = Harness(nativeBinary()).apply {
            response = BoundedRootCommandExecutor.Result.failed("ROOT_REQUIRED")
        }
        assertEquals(
            "ROOT_REQUIRED",
            rootDenied.execute(JSONObject().put("action", "status")).getString("code"),
        )

        val timedOut = Harness(nativeBinary()).apply {
            response = result(exitCode = -2, timedOut = true)
        }
        assertEquals(
            "TIMEOUT",
            timedOut.execute(JSONObject().put("action", "status")).getString("code"),
        )

        val truncated = Harness(nativeBinary()).apply {
            response = result(stdout = "{\"ok\":true,\"data\":{}}\n", truncated = true)
        }
        assertEquals(
            "RESULT_TOO_LARGE",
            truncated.execute(JSONObject().put("action", "status")).getString("code"),
        )
    }

    @Test
    fun nativeErrorsAndLastJsonResponseAreHandled() {
        val stale = Harness(nativeBinary()).apply {
            response = result(
                stdout = JSONObject()
                    .put("id", RuntimeInspectController.REQUEST_ID)
                    .put("ok", false)
                    .put("error", JSONObject().put("code", "STALE_REF").put("message", "对象已移动"))
                    .toString(),
            )
        }
        val staleResult = stale.execute(JSONObject().put("action", "status"))
        assertEquals("STALE_REF", staleResult.getString("code"))
        assertEquals("对象已移动", staleResult.getString("message"))

        val noisy = Harness(nativeBinary()).apply {
            response = result(
                stdout = "diagnostic\n{\"ok\":false,\"error\":{\"code\":\"OLD\"}}\n" +
                    "{\"id\":\"eta_runtime_inspect\",\"ok\":true,\"meta\":{\"request\":1},\"data\":{\"value\":7}}\n",
            )
        }
        val result = noisy.execute(JSONObject().put("action", "status"))
        assertTrue(result.getBoolean("ok"))
        assertEquals(1, result.getJSONObject("meta").getInt("request"))
        assertEquals(7, result.getJSONObject("data").getInt("value"))
    }

    @Test
    fun responseIdProcessTargetsAndSelfContainedActionsAreValidated() {
        val mismatch = Harness(nativeBinary()).apply {
            response = result(stdout = "{\"id\":\"other\",\"ok\":true,\"data\":{}}")
        }
        assertEquals("INVALID_RESPONSE", mismatch.execute(JSONObject().put("action", "status")).getString("code"))

        val harness = Harness(nativeBinary())
        harness.execute(JSONObject().put("action", "status").put("package_name", "bad;id").put("pid", -1))
        harness.execute(JSONObject().put("action", "calibrate").put("package_name", "bad;id"))
        harness.execute(JSONObject().put("action", "roots").put("package_name", "example.app:remote"))
        assertFalse(harness.requests[0].has("pkg"))
        assertFalse(harness.requests[0].has("pid"))
        assertFalse(harness.requests[1].has("pkg"))
        assertEquals("example.app:remote", harness.requests[2].getString("pkg"))

        val before = harness.calls.size
        assertEquals("INVALID_ARGUMENT", harness.execute(JSONObject().put("action", "roots").put("pid", "42")).getString("code"))
        assertEquals("INVALID_ARGUMENT", harness.execute(JSONObject().put("action", "roots").put("pid", 1.5)).getString("code"))
        assertEquals("INVALID_ARGUMENT", harness.execute(JSONObject().put("action", "roots").put("package_name", "example.app:bad;process")).getString("code"))
        assertEquals(before, harness.calls.size)
    }

    @Test
    fun compactTreeKeepsNativeAddressesWindowStateAndSupportsFullTree() {
        val fullNode = JSONObject().put("addr", "0x100").put("className", "android.view.View")
            .put("text", "Submit").put("desc", "send").put("enabled", true)
            .put("clickable", true).put("scrollable", false)
            .put("screenBounds", JSONObject().put("left", 1)).put("privateNativeField", "compact-omits")
            .put("children", org.json.JSONArray().put(JSONObject().put("addr", "0x200").put("className", "Child")))
        val treeData = JSONObject().put("roots", org.json.JSONArray().put(JSONObject()
            .put("rootAddr", "0xroot").put("activityClass", "example.MainActivity")
            .put("hasWindowFocus", true).put("tree", fullNode)))
        val harness = Harness(nativeBinary()).apply { response = success(treeData) }
        val compact = harness.execute(JSONObject().put("action", "tree").put("package_name", "example.app").put("max_nodes", 1)).getJSONObject("data")
        assertTrue(compact.getBoolean("native_views_truncated"))
        assertFalse(compact.getBoolean("accessibility_node_ids"))
        assertFalse(compact.getBoolean("full_tree"))
        val root = compact.getJSONArray("roots").getJSONObject(0)
        assertEquals("example.MainActivity", root.getString("activityClass"))
        assertTrue(root.getBoolean("hasWindowFocus"))
        assertEquals(1, root.getJSONArray("native_views").length())
        assertEquals("0x100", root.getJSONArray("native_views").getJSONObject(0).getString("addr"))
        assertFalse(root.getJSONArray("native_views").getJSONObject(0).has("privateNativeField"))

        val full = harness.execute(JSONObject().put("action", "tree").put("package_name", "example.app").put("full_tree", true))
        assertTrue(harness.requests.all { it.getJSONObject("params").getInt("maxDepth") == 16 })
        assertTrue(full.getJSONObject("data").getJSONArray("roots").getJSONObject(0).getJSONObject("tree").has("privateNativeField"))
    }

    @Test
    fun batchUsesNativeReadOnlyWhitelistAndParameterChecks() {
        val harness = Harness(nativeBinary())
        val queries = org.json.JSONArray().put(JSONObject().put("id", "views").put("op", "tree")
            .put("params", JSONObject().put("maxDepth", 999)))
            .put(JSONObject().put("op", "dumpobj").put("params", JSONObject().put("addr", "0x1234").put("depth", 99)))
        val result = harness.execute(JSONObject().put("action", "batch").put("package_name", "example.app").put("queries", queries))
        assertTrue(result.getBoolean("ok"))
        val sent = harness.requests.single().getJSONObject("params").getJSONArray("queries")
        assertEquals(32, sent.getJSONObject(0).getJSONObject("params").getInt("maxDepth"))
        assertEquals(4, sent.getJSONObject(1).getJSONObject("params").getInt("depth"))
        val before = harness.calls.size
        for (bad in listOf(
            org.json.JSONArray().put(JSONObject().put("op", "batch").put("params", JSONObject())),
            org.json.JSONArray().put(JSONObject().put("op", "roots").put("params", JSONObject().put("unexpected", true))),
            org.json.JSONArray().put(JSONObject().put("op", "whorefs").put("params", JSONObject().put("addr", "bad"))),
        )) {
            assertEquals("INVALID_ARGUMENT", harness.execute(JSONObject().put("action", "batch").put("package_name", "example.app").put("queries", bad)).getString("code"))
        }
        assertEquals(before, harness.calls.size)
    }

    @Test
    fun modelOutputHasA64kBoundary() {
        val harness = Harness(nativeBinary()).apply {
            response = success(JSONObject().put("value", "x".repeat(64_000)))
        }
        val result = harness.execute(JSONObject().put("action", "status"))
        assertFalse(result.getBoolean("ok"))
        assertEquals("RESULT_TOO_LARGE", result.getString("code"))
    }

    @Test
    fun defaultModeExposesOnlyViewTreeAndAdvancedModeSupportsHeap() {
        val default = Harness(nativeBinary(), advanced = false)
        val tree = default.execute(JSONObject().put("action", "tree").put("package_name", "example.app"))
        assertEquals("default", tree.getString("mode"))
        assertTrue(default.requests.single().optBoolean("freeze", false).not())
        val rejected = default.execute(JSONObject().put("action", "instances").put("package_name", "example.app").put("type", "*Session"))
        assertFalse("unexpected native success: $rejected", rejected.getBoolean("ok"))
        assertEquals("INVALID_ARGUMENT", rejected.getString("code"))
        val advanced = Harness(nativeBinary(), advanced = true)
        val heap = advanced.execute(JSONObject().put("action", "instances").put("package_name", "example.app").put("type", "*Session").put("freeze", true))
        assertTrue(heap.getBoolean("ok"))
        assertEquals("advanced", heap.getString("mode"))
        assertTrue(advanced.requests.single().getBoolean("freeze"))
        for (mode in listOf(false, true)) {
            val tools = org.json.JSONArray()
            io.github.mangi.eta.agent.model.catalog.AgentRuntimeInspectToolCatalog.appendTo(tools, mode)
            val properties = tools.getJSONObject(0).getJSONObject("function").getJSONObject("parameters").getJSONObject("properties")
            assertEquals(mode, properties.has("spec"))
            assertEquals(mode, properties.has("freeze"))
        }
    }

    private fun nativeBinary(): File = temporaryFolder.newFile().apply {
        writeText("test binary placeholder")
        check(setExecutable(true))
    }

    private class Harness(binary: File?, private val advanced: Boolean = true) {
        val calls = mutableListOf<Call>()
        var response: BoundedRootCommandExecutor.Result = success()

        private val controller = RuntimeInspectController(
            root = RuntimeInspectController.RootExecutor { command, timeoutMillis, maxOutputBytes, input ->
                calls += Call(command, timeoutMillis, maxOutputBytes, input)
                response
            },
            nativeBinaryProvider = { binary },
            advancedProvider = { advanced },
        )

        val requests: List<JSONObject>
            get() = calls.map { JSONObject(it.input.toString(Charsets.UTF_8).trim()) }

        fun execute(args: JSONObject): JSONObject = JSONObject(controller.execute(args))
    }

    private data class Call(
        val command: String,
        val timeoutMillis: Long,
        val maxOutputBytes: Int,
        val input: ByteArray,
    )

    private companion object {
        fun selfCheckData(): JSONObject {
            fun check(name: String, ok: Boolean = true, detail: String = name) =
                JSONObject().put("name", name).put("ok", ok).put("detail", detail)
            return JSONObject()
                .put("passed", false)
                .put("recalibrated", true)
                .put(
                    "checks",
                    org.json.JSONArray()
                        .put(check("pointer_size_64bit"))
                        .put(check("mirror_string_encoding", false, "java.lang.String not found in heap"))
                        .put(check("class_anchor", detail = "0x6f8dda58 Ljava/lang/Class;"))
                        .put(check("dex_resolution"))
                        .put(check("mirror_class_layout"))
                        .put(check("artfield_layout"))
                        .put(check("compressed_ref", detail = "name_=0x6f9a33b0 -> java.lang.String")),
                )
                .put("layout", JSONObject())
        }

        fun success(data: Any = JSONObject.NULL): BoundedRootCommandExecutor.Result = result(
            stdout = JSONObject().put("id", RuntimeInspectController.REQUEST_ID).put("ok", true).put("data", data).toString() + "\n",
        )

        fun result(
            exitCode: Int = 0,
            stdout: String = "",
            stderr: String = "",
            timedOut: Boolean = false,
            truncated: Boolean = false,
            errorCode: String = "",
        ) = BoundedRootCommandExecutor.Result(
            exitCode = exitCode,
            stdout = stdout,
            stderr = stderr,
            timedOut = timedOut,
            truncated = truncated,
            errorCode = errorCode,
        )
    }
}
