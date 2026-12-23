package io.github.mangi.eta.agent.question

import io.github.mangi.eta.agent.runtime.AgentRunController
import io.github.mangi.eta.agent.runtime.AgentRunCancelledException
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class LiveQuestionsTest {
    private val item = """{"title":"方案","question":"怎么安排？","recommended_option_id":"a","options":[{"id":"a","label":"快速"},{"id":"b","label":"详细"}]}"""
    private fun round(id: String) = LiveQuestions.parse("""{"questions":[$item]}""", id, "run", "call")
    private val yes = listOf(ChoiceDraft(listOf("a")))
    private fun start(q: QuestionRound, c: AgentRunController = AgentRunController()): FutureTask<String> {
        val result = FutureTask<String> { LiveQuestions.await(q, c, 4000) }
        Thread(result).start()
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(2)
        while (LiveQuestions.pending.value[q.conversation] !== q && System.nanoTime() < end) Thread.sleep(2)
        assertSame(q, LiveQuestions.pending.value[q.conversation])
        return result
    }
    @Test fun toolContract() {
        val f = JSONArray().also(LiveQuestions::appendTo).getJSONObject(0).getJSONObject("function")
        assertEquals("ask_user", f.getString("name"))
        assertEquals("questions", f.getJSONObject("parameters").getJSONArray("required").getString(0))
    }
    @Test fun recommendationDoesNotSubmitAndWrongChoicesRejected() {
        val q = round("bad")
        assertTrue(q.drafts.value.single().ids.isEmpty())
        for (ids in listOf(emptyList(), listOf("no"), listOf("a","b"), listOf("a","a"))) {
            assertTrue(runCatching { q.encode(listOf(ChoiceDraft(ids))) }.isFailure)
        }
    }
    @Test fun independentRunsAndStaleClicks() {
        val a = round("a"); val b = round("b")
        val ra = start(a); val rb = start(b)
        assertTrue(LiveQuestions.submit(a, yes))
        assertTrue(ra.get(2, TimeUnit.SECONDS).contains("快速"))
        assertFalse(rb.isDone)
        val next = round("a"); val rn = start(next)
        assertFalse(LiveQuestions.submit(a, yes))
        assertTrue(LiveQuestions.submit(b, listOf(ChoiceDraft(text = "自定义"))))
        assertTrue(rb.get(2, TimeUnit.SECONDS).contains("自定义"))
        assertTrue(LiveQuestions.submit(next, yes))
        assertTrue(rn.get(2, TimeUnit.SECONDS).contains("answered"))
    }
    @Test fun cancelledRunWakes() {
        val c = AgentRunController(); val q = round("cancel")
        val task = start(q, c); c.cancel()
        assertTrue(runCatching { task.get(1, TimeUnit.SECONDS) }.exceptionOrNull()?.cause is AgentRunCancelledException)
        assertFalse(LiveQuestions.submit(q, yes))
    }
    @Test fun steeringInvalidatesCardAndPreservesSupplementForLoop() {
        val controller = AgentRunController()
        val q = round("steering")
        val task = start(q, controller)
        assertTrue(controller.steer("退出访谈"))
        assertEquals("QUESTION_STEERED", JSONObject(task.get(2, TimeUnit.SECONDS)).getString("code"))
        assertFalse(LiveQuestions.submit(q, yes))
        assertEquals("退出访谈", controller.pollSteeringMessage())
    }
    @Test fun timeoutIsNotConsent() {
        val q = round("timeout")
        assertFalse(JSONObject(LiveQuestions.await(q, AgentRunController(), 5)).getBoolean("ok"))
        assertFalse(LiveQuestions.submit(q, yes))
    }
    @Test fun multiAndNote() {
        val multi = JSONObject(item).put("multiple", true)
        val q = LiveQuestions.parse("""{"questions":[$item,$multi]}""", "m", "r", "q")
        val result = JSONObject(q.encode(yes + ChoiceDraft(listOf("a", "b"), "都要"))).getJSONArray("answers")
        assertEquals(2, result.length())
        assertEquals(2, result.getJSONObject(1).getJSONArray("choices").length())
        assertEquals("都要", result.getJSONObject(1).getString("note"))
    }
}
