package io.github.mangi.eta.agent.question

import io.github.mangi.eta.agent.model.catalog.AgentToolSchema
import io.github.mangi.eta.agent.runtime.AgentRunCancelledException
import io.github.mangi.eta.agent.runtime.AgentRunController
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

// Adapted from y2485871697/Eta b0bc031, AgentQuestionToolCatalog and coordinator.
// Runtime and home share one process here. Only the live slot can accept an answer.
internal data class RoundItem(val request: AgentQuestionRequest, val multi: Boolean)
internal data class ChoiceDraft(val ids: List<String> = emptyList(), val text: String = "")
internal class QuestionRound(val items: List<RoundItem>) {
    val conversation = items.first().request.conversationId
    val drafts = MutableStateFlow(List(items.size) { ChoiceDraft() })
    internal val wake = CountDownLatch(1)
    @Volatile internal var result: String? = null

    fun encode(answers: List<ChoiceDraft>): String {
        require(answers.size == items.size)
        val output = JSONArray()
        items.forEachIndexed { index, item ->
            val req = item.request
            val draft = answers[index]
            val note = draft.text.trim()
            require(draft.ids.distinct().size == draft.ids.size && (item.multi || draft.ids.size <= 1))
            val choices = JSONArray()
            if (draft.ids.isEmpty()) {
                require(note.isNotEmpty())
                choices.put(AgentQuestionCodec.resultJson(req, AgentQuestionAnswer("other", otherText = note)))
            } else {
                for (id in draft.ids) {
                    choices.put(AgentQuestionCodec.resultJson(req, AgentQuestionAnswer("option", optionId = id)))
                }
            }
            require(note.length <= 2000)
            output.put(JSONObject().put("index", index + 1).put("title", req.title).put("choices", choices)
                .also { if (draft.ids.isNotEmpty() && note.isNotEmpty()) it.put("note", note) })
        }
        return JSONObject().put("ok", true).put("status", "answered").put("answers", output).toString()
    }
}

internal object LiveQuestions {
    const val NAME = "ask_user"
    private val active = MutableStateFlow<Map<String, QuestionRound>>(emptyMap())
    val pending = active.asStateFlow()

    fun appendTo(tools: JSONArray) {
        val schema = JSONObject("""{
          "type":"object","required":["questions"],"additionalProperties":false,
          "properties":{"questions":{"type":"array","minItems":1,"maxItems":12,"items":{
            "type":"object","required":["title","question","options"],"additionalProperties":false,
            "properties":{
              "title":{"type":"string","maxLength":200},"question":{"type":"string","maxLength":4000},
              "multiple":{"type":"boolean","description":"明确允许多选才设为 true"},
              "recommended_option_id":{"type":"string","description":"推荐项的 id，仅标记，不自动选中"},
              "options":{"type":"array","minItems":2,"maxItems":8,"items":{
                "type":"object","required":["id","label"],"additionalProperties":false,
                "properties":{"id":{"type":"string","maxLength":64},"label":{"type":"string","maxLength":200},"description":{"type":"string","maxLength":1000}}
              }}
            }
          }}}
        }""")
        tools.put(AgentToolSchema.function(NAME,
            "在当前聊天显示点选卡片，等待用户提交后原任务继续。Grilling 每轮必须用它收集所有可独立回答的问题，写明推荐理由，选项 id 须唯一。单独调用，不能混入其他工具。用户可自填或补充。超时不代表同意。", schema))
    }

    fun parse(raw: String, conversation: String, runId: String, callId: String): QuestionRound {
        require(raw.toByteArray().size <= AgentQuestionCodec.MAX_ARGUMENTS_BYTES) { "本轮过长，请拆分" }
        val root = JSONObject(raw)
        val list = if (root.has("questions")) root.getJSONArray("questions") else JSONArray().put(root)
        require(list.length() in 1..12) { "每轮需包含 1–12 个问题" }
        return QuestionRound(List(list.length()) { index ->
            val entry = list.getJSONObject(index)
            val multi = entry.remove("multiple") ?: false
            require(multi is Boolean)
            entry.put("allow_other", true).put("allow_note", true).put("allow_delegation", false)
            val request = AgentQuestionCodec.parseArguments(entry.toString(), conversation, runId,
                callId, UUID.randomUUID().toString(), System.currentTimeMillis())
            RoundItem(request, multi)
        })
    }

    @Synchronized private fun finish(round: QuestionRound, value: String?): Boolean {
        if (active.value[round.conversation] !== round) return false
        active.value = active.value - round.conversation
        round.result = value
        round.wake.countDown()
        return true
    }

    fun submit(round: QuestionRound, answers: List<ChoiceDraft>): Boolean {
        val value = runCatching { round.encode(answers) }.getOrNull() ?: return false
        return finish(round, value)
    }

    fun await(round: QuestionRound, controller: AgentRunController, timeoutMs: Long = 1_800_000L): String {
        controller.throwIfCancelled()
        synchronized(this) {
            check(round.conversation !in active.value) { "当前会话已有待回答问题" }
            active.value = active.value + (round.conversation to round)
        }
        val binding = controller.register { finish(round, null) }
        try {
            val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs)
            while (true) {
                val remaining = deadline - System.nanoTime()
                if (remaining <= 0) { finish(round, null); break }
                if (round.wake.await(minOf(remaining, TimeUnit.MILLISECONDS.toNanos(100)), TimeUnit.NANOSECONDS)) break
                controller.throwIfCancelled()
                if (controller.hasPendingSteering) {
                    finish(round, """{"ok":false,"code":"QUESTION_STEERED","message":"用户发来补充指令，本卡失效。先读取补充再决定后续，不代用户作答。"}""")
                    break
                }
            }
            controller.throwIfCancelled()
            return round.result ?: """{"ok":false,"code":"QUESTION_TIMEOUT","message":"未收到答案。结束本次追问，不要重试或代用户决定。"}"""
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            throw AgentRunCancelledException()
        } finally {
            binding.close()
            finish(round, null)
        }
    }
}
