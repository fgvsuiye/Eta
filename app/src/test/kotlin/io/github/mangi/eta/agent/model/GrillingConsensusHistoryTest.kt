package io.github.mangi.eta.agent.model

import io.github.mangi.eta.agent.memory.AgentMemoryContext
import io.github.mangi.eta.agent.model.provider.*
import io.github.mangi.eta.agent.model.provider.anthropic.AnthropicMessagesRequest
import io.github.mangi.eta.agent.model.provider.gemini.GeminiGenerateContentRequest
import io.github.mangi.eta.agent.model.provider.openai.OpenAiRequestMessages
import io.github.mangi.eta.agent.question.GrillingSession
import io.github.mangi.eta.agent.runtime.AgentRunController
import org.junit.Assert.*
import org.junit.Test

class GrillingConsensusHistoryTest {
    private val config = AgentModelClient.ModelConfig(baseUrl = "https://example.invalid/v1", apiKey = "test",
        model = "test", systemPrompt = "", contextWindow = 128_000, autoCompactionEnabled = false)
    private fun result() = GrillingConsensusHistory.message("run", 2, GrillingSession.Phase.APPROVED,
        """{"ok":true,"status":"answered","answers":[]}""")

    @Test fun roundTripKeepsStableIdAndSupplementOriginWithoutAnyToolApiFields() {
        val message = result()
        val durable = AgentConversationCodec.transcript(listOf(message))
        val recovered = AgentConversationCodec.decodeTranscript(AgentConversationCodec.encodeTranscriptForStorage(durable)).single()
        assertEquals("user-run-grilling-consensus-2", recovered.messageId)
        assertEquals("user", recovered.role)
        assertTrue(recovered.toolCallsJson.isEmpty())
        assertTrue(recovered.toolCallId.isEmpty())
        val restored = AgentConversationCodec.toAgentMessage(recovered) as AgentMessage.User
        assertEquals(message, restored)
        assertEquals(AgentUserTurnOrigin.STEERING, restored.origin)
        assertTrue(GrillingConsensusHistory.isLocalResult(recovered.messageId))
        assertFalse(GrillingConsensusHistory.isLocalResult("user-run-supplement-2"))
        assertFalse(GrillingConsensusHistory.isLocalResult("assistant-run-grilling-consensus-2"))
        assertFalse(GrillingConsensusHistory.isLocalResult("user-run-grilling-consensus-invalid"))
    }

    @Test fun restoredHistoryProjectsToAllThreeProtocolsWithoutInventedCalls() {
        val stored = AgentConversationCodec.transcript(listOf(
            AgentMessage.userText("访谈"), AgentMessage.assistant(content = "完整摘要"), result(),
        ))
        val restored = stored.mapNotNull(AgentConversationCodec::toAgentMessage)
        val openAi = OpenAiRequestMessages.forChatCompletions(restored).toString()
        val anthropic = AnthropicMessagesRequest.build(config, restored).getJSONArray("messages").toString()
        val gemini = GeminiGenerateContentRequest.build(config, restored).getJSONArray("contents").toString()
        for (wire in listOf(openAi, anthropic, gemini)) {
            assertTrue(wire.contains("运行时补充"))
            for (forbidden in listOf("\"tool_calls\"", "\"tool_call_id\"", "\"tool_use\"", "\"tool_result\"",
                "\"functionCall\"", "\"functionResponse\"", "_eta_message_id", "STEERING")) {
                assertFalse("$forbidden in $wire", wire.contains(forbidden))
            }
        }
    }

    @Test fun localCardDoesNotCountAsConsumedSteeringInContextCheckpoint() {
        var snapshot: AgentContextSnapshot? = null
        // The compactor rejects a summary larger than its source; provide realistic foldable history.
        val messages = mutableListOf<AgentMessage>(AgentMessage.userText("初始请求"),
            AgentMessage.assistant(content = "完整摘要与已查明的设计约束。".repeat(1000)))
        val provider = object : AgentProviderClient {
            override val id = "unused"
            override val capabilities = ProviderCapabilities(EndpointKind.CHAT_COMPLETIONS)
            override fun complete(request: ProviderRequest, runController: AgentRunController,
                onEvent: (ProviderEvent) -> Unit): ProviderResponse =
                ProviderResponse(AgentMessage.assistant(content = "已确认此前约束，继续处理补充请求。"))
        }
        val context = AgentContextSession(config, messages, 0, "run", provider, AgentRunController(), {},
            { snapshot = it }, { 2 })
        messages += result()
        context.userAppended(isSupplement = false)
        messages += AgentMessage.userText("真实插话")
        context.userAppended()
        context.compact(force = true)
        val checkpoint = checkNotNull(snapshot)
        assertEquals(3, checkpoint.consumedUserTurns)
        assertEquals(1, checkpoint.consumedSupplementCount)
        assertEquals(2, checkpoint.consumedTranscriptMessages)
    }
}
