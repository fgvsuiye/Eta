package io.github.mangi.eta.agent.model

import io.github.mangi.eta.agent.model.format.AgentTraceFormatter
import io.github.mangi.eta.agent.model.provider.*
import io.github.mangi.eta.agent.question.*
import io.github.mangi.eta.agent.runtime.AgentRunController
import io.github.mangi.eta.agent.runtime.ipc.AgentEvent
import org.junit.Assert.*
import org.junit.Test

class GrillingLoopTest {
    private fun text(value: String) = AgentMessage.assistant(content = value)
    private fun writeCall() = AgentMessage.assistant(
        toolCalls = listOf(AgentModelClient.ToolCall("write", "write_file", """{"path":"/tmp/test","content":"test"}""")),
        stopReason = AssistantStopReason.TOOL_USE,
    )
    private data class Outcome(
        val result: AgentLoop.Result,
        val transcript: List<AgentMessage>,
        val requests: List<List<AgentMessage>>,
        val executed: List<String>,
        val events: List<AgentEvent>,
    )
    private fun run(
        session: GrillingSession,
        responses: List<AgentMessage.Assistant>,
        controller: AgentRunController = AgentRunController(),
        answer: String = GrillingSession.CONFIRM,
        endpoint: EndpointKind = EndpointKind.CHAT_COMPLETIONS,
        duringCard: (() -> Unit)? = null,
        extraTools: List<String> = emptyList(),
        answerNote: String = "",
    ): Outcome {
        var step = 0
        val requests = mutableListOf<List<AgentMessage>>()
        val transcript = mutableListOf<AgentMessage>()
        val executed = mutableListOf<String>()
        val events = mutableListOf<AgentEvent>()
        val provider = object : AgentProviderClient {
            override val id = "grilling-test"
            override val capabilities = ProviderCapabilities(endpoint)
            override fun complete(request: ProviderRequest, runController: AgentRunController,
                onEvent: (ProviderEvent) -> Unit): ProviderResponse {
                requests += request.messages.toList()
                check(step < responses.size) { "Unexpected extra round: $step" }
                return ProviderResponse(responses[step++])
            }
        }
        val loop = AgentLoop(
            config = AgentModelClient.ModelConfig(baseUrl = "https://example.invalid/v1", apiKey = "test",
                model = "test", contextWindow = 128_000, systemPrompt = "", autoCompactionEnabled = false),
            messages = mutableListOf(AgentMessage.userText("grilling")),
            tools = (listOf("ask_user", "write_file") + extraTools).map { AgentToolDefinition(it) },
            provider = provider, runController = controller,
            traceFormatter = AgentTraceFormatter(), onEvent = events::add, transcript = transcript,
            operationId = "run", grilling = session,
            toolExecutor = AgentModelClient.ToolExecutor { call ->
                executed += call.name
                if (call.name == "ask_user") {
                    duringCard?.invoke()
                    val round = LiveQuestions.parse(call.argumentsJson, "conversation", "run", call.id)
                    AgentModelClient.ToolResult(if (answer == "timeout") {
                        """{"ok":false,"code":"QUESTION_TIMEOUT"}"""
                    } else if (answer == "steered") {
                        """{"ok":false,"code":"QUESTION_STEERED"}"""
                    } else round.encode(listOf(ChoiceDraft(listOf(answer), answerNote))))
                } else AgentModelClient.ToolResult("""{"ok":true}"""")
            },
        )
        return Outcome(loop.run(), transcript, requests, executed, events)
    }

    @Test fun prematureWritesAreBlockedThenRuntimeCardUnblocksAfterRealConfirmation() {
        val session = GrillingSession(GrillingSession.Phase.INTERVIEWING)
        val outcome = run(session, listOf(writeCall(), text("完整共识摘要"), writeCall(), text("已执行")))
        assertEquals(listOf("ask_user", "write_file"), outcome.executed)
        assertTrue(outcome.transcript.toString().contains("GRILLING_CONSENSUS_REQUIRED"))
        assertEquals(GrillingSession.Phase.APPROVED, session.phase)
        assertEquals("已执行", outcome.result.content)
    }

    @Test fun consolidatedReadBatchPassesBothGuardsButMixedWriteBatchIsAtomicRejected() {
        val names = listOf("device_info", "personal_search", "personal_activity", "read_personal_item",
            "calendar", "alarm", "note")
        val reads = listOf(
            "device_info" to """{"target":"status"}""",
            "personal_search" to """{"source":"notification_history"}""",
            "personal_activity" to """{"kind":"health"}""",
            "read_personal_item" to """{"ref":"sample"}""",
            "calendar" to """{"action":"search"}""",
            "calendar" to """{"action":"read","event_id":"1"}""",
            "calendar" to """{"action":"list_calendars"}""",
            "alarm" to """{"action":"list_alarms"}""",
            "alarm" to """{"action":"list_timers"}""",
            "note" to """{"action":"search"}""",
            "note" to """{"action":"read","note_id":"1"}""",
        ).mapIndexed { index, (name, args) -> AgentModelClient.ToolCall("fact-$index", name, args) }
        val readBatch = AgentMessage.assistant(toolCalls = reads, stopReason = AssistantStopReason.TOOL_USE)
        val session = GrillingSession(GrillingSession.Phase.INTERVIEWING)
        val outcome = run(session, listOf(readBatch, text("完整摘要"), text("已暂停")),
            answer = GrillingSession.STOP, extraTools = names)
        assertEquals(reads.map { it.name } + "ask_user", outcome.executed)
        assertFalse(outcome.transcript.toString().contains("GRILLING_CONSENSUS_REQUIRED"))
        for ((name, args) in listOf("calendar" to """{"action":"create"}""",
            "alarm" to """{"action":"create_timer","duration_seconds":60}""",
            "note" to """{"action":"create","content":"test"}""")) {
            val mixed = AgentMessage.assistant(toolCalls = listOf(reads.first(),
                AgentModelClient.ToolCall("write", name, args)), stopReason = AssistantStopReason.TOOL_USE)
            val blocked = run(GrillingSession(GrillingSession.Phase.INTERVIEWING),
                listOf(mixed, text("摘要"), text("已暂停")), answer = GrillingSession.STOP, extraTools = names)
            assertEquals(listOf("ask_user"), blocked.executed)
            assertTrue(blocked.transcript.toString().contains("GRILLING_CONSENSUS_REQUIRED"))
        }
    }

    @Test fun stopWithNoteNeverCreatesAnotherCardAndNextOrdinaryTaskRunsNormally() {
        val session = GrillingSession(GrillingSession.Phase.INTERVIEWING)
        val stopped = run(session, listOf(text("共识摘要"), text("已暂停")),
            answer = GrillingSession.STOP, answerNote = "暂时别做")
        assertEquals(listOf("ask_user"), stopped.executed)
        assertEquals(GrillingSession.Phase.PAUSED, session.phase)
        session.userMessage("写一个排序函数")
        val next = run(session, listOf(writeCall(), text("已完成")))
        assertEquals(listOf("write_file"), next.executed)
        assertEquals(GrillingSession.Phase.OFF, session.phase)
    }

    @Test fun chineseExitVariantsReleaseTheBatchGuard() {
        for (command in listOf("直接执行这个方案", "直接执行吧", "别问了直接做", "不用问了按推荐方案做")) {
            val session = GrillingSession(GrillingSession.Phase.INTERVIEWING)
            val controller = AgentRunController().also { it.steer(command) }
            val outcome = run(session, listOf(writeCall(), text("已完成")), controller)
            assertEquals(command, listOf("write_file"), outcome.executed)
            assertEquals(command, GrillingSession.Phase.OFF, session.phase)
        }
    }

    @Test fun truncatedSummaryNeverCreatesConsentCard() {
        val session = GrillingSession(GrillingSession.Phase.INTERVIEWING)
        val result = run(session, listOf(AgentMessage.assistant(
            content = "尚未完整输出的摘要", stopReason = AssistantStopReason.OUTPUT_LIMIT,
        )))
        assertTrue(result.executed.isEmpty())
        assertFalse(session.allowsTool("write_file"))
        assertFalse(result.transcript.filterIsInstance<AgentMessage.User>().any {
            GrillingConsensusHistory.isLocalResult(it.messageId)
        })
    }

    @Test fun ordinaryExplicitTasksDoNotCreateInterviewCards() {
        val result = run(GrillingSession(), listOf(writeCall(), text("已完成")))
        assertEquals(listOf("write_file"), result.executed)
        assertFalse(result.transcript.filterIsInstance<AgentMessage.User>().any {
            GrillingConsensusHistory.isLocalResult(it.messageId)
        })
    }

    @Test fun timeoutStopsWithoutASecondCardAndDoesNotApprove() {
        val session = GrillingSession(GrillingSession.Phase.INTERVIEWING)
        val result = run(session, listOf(text("共识摘要"), text("尚未确认，已暂停")), answer = "timeout")
        assertEquals(listOf("ask_user"), result.executed)
        assertEquals(GrillingSession.Phase.PAUSED, session.phase)
    }

    @Test fun steeringExitIsAppliedBeforeNextToolBatch() {
        val session = GrillingSession(GrillingSession.Phase.INTERVIEWING)
        val controller = AgentRunController().also { it.steer("跳过访谈") }
        val result = run(session, listOf(writeCall(), text("已完成")), controller)
        assertEquals(listOf("write_file"), result.executed)
        assertEquals(GrillingSession.Phase.OFF, session.phase)
    }

    @Test fun exitWhileWaitingDoesNotGetSealedOrApproveTheExpiredCard() {
        val session = GrillingSession(GrillingSession.Phase.INTERVIEWING)
        val controller = AgentRunController()
        val result = run(session, listOf(text("摘要"), writeCall(), text("按新指令完成")), controller,
            answer = "steered", duringCard = { assertTrue(controller.steer("退出访谈")) })
        assertEquals(listOf("ask_user", "write_file"), result.executed)
        assertEquals(GrillingSession.Phase.OFF, session.phase)
        val supplement = result.requests[1].filterIsInstance<AgentMessage.User>().last()
        assertTrue(supplement.plainText().contains("退出访谈"))
    }

    @Test fun localConsensusUsesOnlyUserHistoryAndStillEmitsToolLifecycleForEveryProtocol() {
        for (endpoint in listOf(EndpointKind.CHAT_COMPLETIONS, EndpointKind.ANTHROPIC_MESSAGES,
            EndpointKind.GEMINI_GENERATE_CONTENT, EndpointKind.GEMINI_INTERACTIONS)) {
            val signedSummary = AgentMessage.Assistant(
                blocks = listOf(AgentAssistantBlock.Thinking("reasoning", "original-thinking-signature"),
                    AgentAssistantBlock.Text("共识摘要", "original-text-signature")),
                replayState = ProviderReplayState.AnthropicSignedTurn(hasToolCalls = false),
            )
            val result = run(GrillingSession(GrillingSession.Phase.INTERVIEWING),
                listOf(signedSummary, text("确认后完成")), endpoint = endpoint)
            val nextRequest = result.requests[1]
            assertEquals(1, nextRequest.filterIsInstance<AgentMessage.Assistant>().size)
            val original = nextRequest.filterIsInstance<AgentMessage.Assistant>().single()
            assertEquals(signedSummary.blocks, original.blocks)
            assertSame(signedSummary.replayState, original.replayState)
            assertTrue(original.toolCalls.isEmpty())
            assertTrue(nextRequest.none { it is AgentMessage.ToolResult })
            val cardResult = nextRequest.last() as AgentMessage.User
            assertEquals("user-run-grilling-consensus-1", cardResult.messageId)
            assertEquals(AgentUserTurnOrigin.STEERING, cardResult.origin)
            assertTrue(cardResult.plainText().contains("APPROVED"))
            assertEquals(cardResult, result.transcript.filterIsInstance<AgentMessage.User>().single())
            assertEquals(1, result.events.filterIsInstance<AgentEvent.ToolStarted>().count { it.name == "ask_user" })
            assertEquals(1, result.events.filterIsInstance<AgentEvent.ToolFinished>().count { it.name == "ask_user" })
        }
    }
}
