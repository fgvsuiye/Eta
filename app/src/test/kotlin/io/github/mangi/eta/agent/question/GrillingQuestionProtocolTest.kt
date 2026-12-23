package io.github.mangi.eta.agent.question

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class GrillingQuestionProtocolTest {
    private fun response(id: String, note: String = ""): String {
        val round = LiveQuestions.parse(GrillingQuestionProtocol.consensusArguments("共识摘要"), "c", "r", "owned")
        return round.encode(listOf(ChoiceDraft(listOf(id), note)))
    }

    @Test fun runtimeCardUsesExistingQuestionCodecAndDoesNotPreselect() {
        val round = LiveQuestions.parse(GrillingQuestionProtocol.consensusArguments("摘要"), "c", "r", "owned")
        assertEquals(GrillingSession.CONFIRM, round.items.single().request.recommendedOptionId)
        assertTrue(round.drafts.value.single().ids.isEmpty())
        assertFalse(round.items.single().multi)
        assertEquals(3, round.items.single().request.options.size)
    }

    @Test fun realEncodedAnswerApprovesOnlyMatchingCall() {
        val session = GrillingSession(GrillingSession.Phase.INTERVIEWING)
        session.beginConsensus("owned")
        val raw = response(GrillingSession.CONFIRM)
        GrillingQuestionProtocol.accept(session, "stale", raw)
        assertTrue(session.active)
        GrillingQuestionProtocol.accept(session, "owned", raw)
        assertEquals(GrillingSession.Phase.APPROVED, session.phase)
    }

    @Test fun noteAndOtherTextCannotImplicitlyApprove() {
        val session = GrillingSession(GrillingSession.Phase.INTERVIEWING)
        session.beginConsensus("owned")
        GrillingQuestionProtocol.accept(session, "owned", response(GrillingSession.CONFIRM, "但先改一下"))
        assertEquals(GrillingSession.Phase.INTERVIEWING, session.phase)
        session.beginConsensus("owned")
        val round = LiveQuestions.parse(GrillingQuestionProtocol.consensusArguments("摘要"), "c", "r", "owned")
        GrillingQuestionProtocol.accept(session, "owned", round.encode(listOf(ChoiceDraft(text = "确认但是别执行"))))
        assertTrue(session.active)
    }

    @Test fun uniqueStopWithANotePausesWithoutFurtherQuestions() {
        val session = GrillingSession(GrillingSession.Phase.INTERVIEWING)
        session.beginConsensus("owned")
        GrillingQuestionProtocol.accept(session, "owned", response(GrillingSession.STOP, "先暂停，我再想想"))
        assertEquals(GrillingSession.Phase.PAUSED, session.phase)
        assertFalse(session.needsConsensus)
        assertFalse(session.allowsTool("ask_user"))
        assertFalse(session.allowsTool("write_file"))
    }

    @Test fun timeoutAndMalformedResultsPauseWithoutAutomaticRetry() {
        for (raw in listOf("not json", "{}", """{"ok":false,"code":"QUESTION_TIMEOUT"}""")) {
            val session = GrillingSession(GrillingSession.Phase.INTERVIEWING)
            session.beginConsensus("owned")
            GrillingQuestionProtocol.accept(session, "owned", raw)
            assertEquals(GrillingSession.Phase.PAUSED, session.phase)
            assertFalse(session.needsConsensus)
        }
    }

    @Test fun malformedExtraAnswersAndChoicePayloadsCannotAuthorize() {
        val valid = response(GrillingSession.CONFIRM)
        val malformed = listOf(
            JSONObject(valid).also { it.getJSONArray("answers").put(JSONObject()) },
            JSONObject(valid).also { it.getJSONArray("answers").getJSONObject(0).getJSONArray("choices").put("invalid") },
            JSONObject(valid).also { it.getJSONArray("answers").getJSONObject(0).getJSONArray("choices")
                .getJSONObject(0).put("other_text", "不要执行") },
        )
        for (raw in malformed) {
            val session = GrillingSession(GrillingSession.Phase.INTERVIEWING)
            session.beginConsensus("owned")
            GrillingQuestionProtocol.accept(session, "owned", raw.toString())
            assertEquals(GrillingSession.Phase.INTERVIEWING, session.phase)
            assertFalse(session.allowsTool("write_file"))
        }
    }

    @Test fun summaryIsBoundedAndPauseDoesNotAuthorize() {
        val arguments = GrillingQuestionProtocol.consensusArguments("摘要".repeat(5000))
        val question = JSONObject(arguments).getJSONArray("questions").getJSONObject(0).getString("question")
        assertTrue(question.length <= 4000)
        val session = GrillingSession(GrillingSession.Phase.INTERVIEWING)
        session.beginConsensus("owned")
        GrillingQuestionProtocol.accept(session, "owned", response(GrillingSession.STOP))
        assertEquals(GrillingSession.Phase.PAUSED, session.phase)
        assertFalse(session.allowsTool("write_file"))
    }
}
