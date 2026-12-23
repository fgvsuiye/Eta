package io.github.mangi.eta.agent.device

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RuntimeInspectionProbeTest {
    @Test
    fun checkingDeduplicatesReentrantAndRapidRequests() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        lateinit var probe: RuntimeInspectionProbe
        var calls = 0
        var nestedStart: Boolean? = null
        var statusInsideCheck: RuntimeInspectionStatus? = null
        probe = RuntimeInspectionProbe(
            scope = scope,
            rootAvailable = { true },
            connectionCheck = {
                calls++
                statusInsideCheck = probe.status.value
                nestedStart = probe.probe()
                RuntimeInspectionStatus.Ready("0.1.2")
            },
        )

        assertEquals(RuntimeInspectionStatus.Idle, probe.status.value)
        assertTrue(probe.probe())

        assertEquals(1, calls)
        assertEquals(RuntimeInspectionStatus.Checking, statusInsideCheck)
        assertEquals(false, nestedStart)
        assertEquals(RuntimeInspectionStatus.Ready("0.1.2"), probe.status.value)
        scope.cancel()
    }

    @Test
    fun missingRootNeverStartsCheckAndGrantAllowsRetry() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        var granted = false
        var calls = 0
        val probe = RuntimeInspectionProbe(
            scope = scope,
            rootAvailable = { granted },
            connectionCheck = {
                calls++
                RuntimeInspectionStatus.Ready(null)
            },
        )

        assertFalse(probe.probe())
        assertEquals(RuntimeInspectionStatus.RootRequired, probe.status.value)
        assertEquals(0, calls)

        granted = true
        assertTrue(probe.probe())
        assertEquals(1, calls)
        assertEquals(RuntimeInspectionStatus.Ready(null), probe.status.value)
        scope.cancel()
    }

    @Test
    fun exceptionBecomesVisibleFailureAndDoesNotBlockRetry() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        var attempts = 0
        val probe = RuntimeInspectionProbe(
            scope = scope,
            rootAvailable = { true },
            connectionCheck = {
                attempts++
                if (attempts == 1) throw IllegalStateException("executor unavailable")
                RuntimeInspectionStatus.Ready(null)
            },
        )

        assertTrue(probe.probe())
        assertEquals(
            RuntimeInspectionStatus.Failed("executor unavailable"),
            probe.status.value,
        )
        assertTrue(probe.probe())
        assertEquals(RuntimeInspectionStatus.Ready(null), probe.status.value)
        scope.cancel()
    }

    @Test
    fun workflowPingsThenSelfChecksEtaPackage() {
        val requests = mutableListOf<JSONObject>()

        val result = runRuntimeInspectionConnectionCheck(
            packageName = "io.github.mangi.eta.l",
            failureMessage = "self-check failed",
            execute = { request ->
                requests += request
                when (request.getString("action")) {
                    "ping" -> success(JSONObject().put("version", "0.1.2"))
                    "selfcheck" -> success(JSONObject().put("passed", true))
                    else -> error("unexpected action")
                }
            },
        )

        assertEquals(RuntimeInspectionStatus.Ready("0.1.2"), result)
        assertEquals(listOf("ping", "selfcheck"), requests.map { it.getString("action") })
        assertEquals(10_000, requests[0].getInt("timeout_ms"))
        assertFalse(requests[0].has("package_name"))
        assertEquals("io.github.mangi.eta.l", requests[1].getString("package_name"))
        assertTrue(requests[1].getBoolean("auto_recalibrate"))
        assertEquals(25_000, requests[1].getInt("timeout_ms"))
    }

    @Test
    fun pingFailureStopsBeforeSelfCheckAndUsesControllerMessage() {
        val requests = mutableListOf<JSONObject>()

        val result = runRuntimeInspectionConnectionCheck(
            packageName = "io.github.mangi.eta.l",
            failureMessage = "self-check failed",
            execute = { request ->
                requests += request
                JSONObject()
                    .put("ok", false)
                    .put("code", "TIMEOUT")
                    .put("message", "ping timed out")
                    .toString()
            },
        )

        assertEquals(RuntimeInspectionStatus.Failed("ping timed out"), result)
        assertEquals(1, requests.size)
    }

    @Test
    fun selfCheckFailureListsOnlyFailedChecks() {
        val checks = JSONArray()
            .put(JSONObject().put("name", "pointer_size_64bit").put("ok", true))
            .put(
                JSONObject()
                    .put("name", "mirror_string_encoding")
                    .put("ok", false)
                    .put("detail", "missing String.name_"),
            )
            .put(JSONObject().put("name", "class_anchor").put("ok", false))

        val result = runRuntimeInspectionConnectionCheck(
            packageName = "io.github.mangi.eta.l",
            failureMessage = "self-check failed",
            execute = { request ->
                when (request.getString("action")) {
                    "ping" -> success(JSONObject())
                    "selfcheck" -> success(
                        JSONObject().put("passed", false).put("checks", checks),
                    )
                    else -> error("unexpected action")
                }
            },
        )

        assertEquals(
            RuntimeInspectionStatus.Failed(
                "self-check failed\n" +
                    "mirror_string_encoding: missing String.name_\n" +
                    "class_anchor",
            ),
            result,
        )
    }

    @Test
    fun nestedRootErrorHasDedicatedState() {
        val result = runRuntimeInspectionConnectionCheck(
            packageName = "io.github.mangi.eta.l",
            failureMessage = "self-check failed",
            execute = {
                JSONObject().put("ok", false).put(
                    "error",
                    JSONObject().put("code", "ROOT_REQUIRED").put("message", "denied"),
                ).toString()
            },
        )

        assertEquals(RuntimeInspectionStatus.RootRequired, result)
    }

    @Test
    fun malformedResponseUsesLocalizedFallbackAndNoVersion() {
        assertEquals(
            "self-check failed",
            RuntimeInspectionProbeResults.failureMessage("not-json", "self-check failed"),
        )
        assertFalse(RuntimeInspectionProbeResults.isSuccessful("not-json"))
        assertFalse(RuntimeInspectionProbeResults.selfCheckPassed("not-json"))
        assertNull(RuntimeInspectionProbeResults.version("not-json"))
    }

    private fun success(data: JSONObject): String =
        JSONObject().put("ok", true).put("data", data).toString()
}
