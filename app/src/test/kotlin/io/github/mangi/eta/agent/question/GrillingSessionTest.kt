package io.github.mangi.eta.agent.question

import org.junit.Assert.*
import org.junit.Test

class GrillingSessionTest {
    @Test fun explicitCommandsEnterButMentionsAndNormalRequestsDoNot() {
        for (command in listOf("grilling", "/grilling", "/grilling on", "Grill me about my plan",
            "拷问我", "需求访谈：设计一个应用", "先问清楚，再执行", "请先问我，确定需求", "继续访谈")) {
            assertEquals(command, GrillingSession.Intent.START, GrillingSession.intent(command))
        }
        for (normal in listOf("打开微信", "写一个排序函数", "grilling 是什么意思？",
            "skill 中的 grilling 能不能做进软件", "把 grilling 写进软件", "`grilling`", "读取 grilling/SKILL.md")) {
            assertEquals(normal, GrillingSession.Intent.NONE, GrillingSession.intent(normal))
        }
    }

    @Test fun exitCommandsOverrideAnActiveInterview() {
        for (command in listOf("跳过访谈", "退出需求访谈，直接做", "别问了", "直接执行", "/grilling off",
            "直接执行这个方案", "直接执行吧", "别问了直接做", "不用问了按推荐方案做",
            "请直接执行这个方案", "别问了，直接做", "不用问了，按推荐方案做")) {
            val session = GrillingSession(GrillingSession.Phase.INTERVIEWING)
            session.userMessage(command)
            assertEquals(command, GrillingSession.Phase.OFF, session.phase)
            assertTrue(session.allowsTool("write_file"))
        }
    }

    @Test fun onlyExactRuntimeConsensusAnswerApproves() {
        val session = GrillingSession(GrillingSession.Phase.INTERVIEWING)
        session.beginConsensus("owned")
        session.answered("model-generated", true, listOf(GrillingSession.CONFIRM), false)
        assertTrue(session.active)
        session.answered("owned", true, listOf(GrillingSession.CONFIRM), false)
        assertEquals(GrillingSession.Phase.APPROVED, session.phase)
        assertTrue(session.allowsTool("terminal"))
        session.finish(true)
        assertEquals(GrillingSession.Phase.OFF, session.phase)
    }

    @Test fun freeTextAndRevisionAreNotApproval() {
        val session = GrillingSession(GrillingSession.Phase.INTERVIEWING)
        for ((ids, freeText) in listOf(listOf(GrillingSession.CONFIRM) to true,
            listOf(GrillingSession.REVISE) to false, emptyList<String>() to true,
            listOf(GrillingSession.CONFIRM, GrillingSession.STOP) to false)) {
            session.beginConsensus("c")
            session.answered("c", true, ids, freeText)
            assertEquals(GrillingSession.Phase.INTERVIEWING, session.phase)
        }
    }

    @Test fun timeoutAndPauseBlockReaskingAndResumeOnlyOnExplicitCommand() {
        val saved = mutableListOf<GrillingSession.Phase>()
        val session = GrillingSession(GrillingSession.Phase.INTERVIEWING, saved::add)
        session.beginConsensus("c")
        session.answered("c", false, emptyList(), false)
        assertEquals(GrillingSession.Phase.PAUSED, session.phase)
        assertFalse(session.needsConsensus)
        assertFalse(session.allowsTool("ask_user"))
        assertFalse(session.allowsTool("write_file"))
        session.userMessage("继续访谈，补充：先只支持本机")
        assertEquals(GrillingSession.Phase.INTERVIEWING, session.phase)
        assertTrue(session.allowsTool("ask_user"))
        assertEquals(2, saved.size)
    }

    @Test fun pausedSessionDoesNotCaptureTheNextOrdinaryTask() {
        for (request in listOf("打开微信", "写一个排序函数", "补充：先只支持本机")) {
            val session = GrillingSession(GrillingSession.Phase.PAUSED)
            session.userMessage(request)
            assertEquals(request, GrillingSession.Phase.OFF, session.phase)
            assertTrue(session.allowsTool("write_file"))
            assertFalse(session.needsConsensus)
        }
    }

    @Test fun stopWithANoteStillPausesButConfirmationWithANoteDoesNotApprove() {
        val session = GrillingSession(GrillingSession.Phase.INTERVIEWING)
        session.beginConsensus("owned")
        session.answered("stale", true, listOf(GrillingSession.STOP), true)
        assertEquals(GrillingSession.Phase.INTERVIEWING, session.phase)
        session.answered("owned", true, listOf(GrillingSession.STOP), true)
        assertEquals(GrillingSession.Phase.PAUSED, session.phase)
        assertFalse(session.allowsTool("ask_user"))
        assertFalse(session.allowsTool("write_file"))
        session.userMessage("继续访谈")
        session.beginConsensus("next")
        session.answered("next", true, listOf(GrillingSession.CONFIRM), true)
        assertEquals(GrillingSession.Phase.INTERVIEWING, session.phase)
    }

    @Test fun featureQuestionsAndQuotedExitExamplesAreNotCommands() {
        for (question in listOf("直接执行是什么意思", "直接执行是什么意思？", "直接执行，是什么意思？",
            "直接执行这个方案是什么意思？", "直接执行吧是什么意思？", "别问了是什么意思？",
            "不用问了怎么理解？", "“直接执行”是什么意思？", "问‘直接执行是什么意思’", "`直接执行`")) {
            assertEquals(question, GrillingSession.Intent.NONE, GrillingSession.intent(question))
            val session = GrillingSession(GrillingSession.Phase.INTERVIEWING)
            session.userMessage(question)
            assertEquals(question, GrillingSession.Phase.INTERVIEWING, session.phase)
        }
    }

    @Test fun consolidatedFactToolsResolveSelectorsAndNeverAllowWriteActions() {
        val session = GrillingSession(GrillingSession.Phase.INTERVIEWING)
        val reads = listOf(
            "device_info" to """{"target":"status"}""",
            "device_info" to """{"target":"flashlight"}""",
            "device_info" to """{"target":"setting"}""",
            "personal_search" to """{"source":"notification_history"}""",
            "personal_search" to """{"source":"clipboard_history"}""",
            "personal_search" to """{"source":"personal_orders"}""",
            "personal_activity" to """{"kind":"health"}""",
            "personal_activity" to """{"kind":"environment"}""",
            "calendar" to """{"action":"list_calendars"}""",
            "calendar" to """{"action":"search"}""",
            "calendar" to """{"action":"read","event_id":"1"}""",
            "alarm" to """{"action":"list_alarms"}""",
            "alarm" to """{"action":"list_timers"}""",
            "note" to """{"action":"search"}""",
            "note" to """{"action":"read","note_id":"1"}""",
            "read_personal_item" to """{"ref":"sample"}""",
        )
        for ((name, args) in reads) assertTrue("$name $args", session.allowsTool(name, args))
        for ((name, actions) in listOf(
            "calendar" to listOf("create", "batch_create", "update", "delete"),
            "alarm" to listOf("create_alarm", "create_timer", "update_time", "set_enabled", "delete"),
            "note" to listOf("create", "delete"),
            "device_control" to listOf("volume", "media", "flashlight", "switch"),
        )) {
            for (action in actions) assertFalse("$name $action",
                session.allowsTool(name, """{"action":"$action"}"""))
        }
        for (name in listOf("calendar", "alarm", "note", "device_info", "personal_search", "personal_activity")) {
            for (args in listOf("{}", "not json", """{"action":"unknown","target":"unknown","source":"unknown","kind":"unknown"}""")) {
                assertFalse("$name $args", session.allowsTool(name, args))
            }
        }
        assertFalse(session.allowsTool("create_calendar_event"))
        assertFalse(session.allowsTool("set_timer"))
        assertFalse(session.allowsTool("read_credentials", """{"kind":"wifi"}"""))
    }

    @Test fun failureDoesNotCarryApprovalIntoAnotherRun() {
        val session = GrillingSession(GrillingSession.Phase.INTERVIEWING)
        session.beginConsensus("c")
        session.answered("c", true, listOf(GrillingSession.CONFIRM), false)
        session.finish(false)
        assertEquals(GrillingSession.Phase.PAUSED, session.phase)
        assertFalse(session.allowsTool("terminal"))
        assertFalse(session.needsConsensus)
    }

    @Test fun sessionsAreIndependentAndFactLookupIsAllowed() {
        val a = GrillingSession()
        val b = GrillingSession()
        a.userMessage("grilling")
        assertFalse(a.allowsTool("terminal"))
        assertFalse(a.allowsTool("mcp_remote_write"))
        assertFalse(a.allowsTool("subagent"))
        assertTrue(a.allowsTool("read_file"))
        assertTrue(a.allowsTool("web_search"))
        assertTrue(b.allowsTool("terminal"))
        assertEquals(GrillingSession.Phase.OFF, b.phase)
    }

    @Test fun processRecoveryResumesInterviewButNeverReplaysConsent() {
        assertEquals(GrillingSession.Phase.OFF, GrillingSession.restore(null))
        assertEquals(GrillingSession.Phase.OFF, GrillingSession.restore("old-unknown-format"))
        assertEquals(GrillingSession.Phase.INTERVIEWING, GrillingSession.restore("INTERVIEWING"))
        assertEquals(GrillingSession.Phase.PAUSED, GrillingSession.restore("PAUSED"))
        assertEquals(GrillingSession.Phase.PAUSED, GrillingSession.restore("APPROVED"))
    }

    @Test fun builtinSkillAliasesDoNotMatchOtherSkills() {
        assertTrue(GrillingSession.isBuiltinSkill("grilling"))
        assertTrue(GrillingSession.isBuiltinSkill("/data/skills/grilling/SKILL.md"))
        assertTrue(GrillingSession.isBuiltinSkill("/data/skills/Grilling/skill.MD/"))
        assertTrue(GrillingSession.isBuiltinSkill("C:\\skills\\grilling\\SKILL.md"))
        assertFalse(GrillingSession.isBuiltinSkill("/data/skills/grilling-helper/SKILL.md"))
        assertFalse(GrillingSession.isBuiltinSkill("grilling-helper"))
        assertFalse(GrillingSession.isBuiltinSkill(""))
    }
}
