package io.github.mangi.eta.agent.question

import org.json.JSONArray
import org.json.JSONObject

internal object GrillingQuestionProtocol {
    fun consensusArguments(summary: String): String {
        val options = JSONArray()
            .put(JSONObject().put("id", GrillingSession.CONFIRM).put("label", "确认共识并执行")
                .put("description", "仅当摘要与预期一致时选择；确认后才允许实际操作。"))
            .put(JSONObject().put("id", GrillingSession.REVISE).put("label", "补充或修改后继续访谈"))
            .put(JSONObject().put("id", GrillingSession.STOP).put("label", "暂停，不执行"))
        val question = "请核对刚才的共识摘要：\n" + summary.take(3700) +
            if (summary.length > 3700) "\n（完整摘要见上一条回复。）" else ""
        return JSONObject().put("questions", JSONArray().put(JSONObject()
            .put("title", "共识确认").put("question", question)
            .put("recommended_option_id", GrillingSession.CONFIRM).put("options", options))).toString()
    }

    fun accept(session: GrillingSession, callId: String, raw: String) {
        val result = runCatching { JSONObject(raw) }.getOrNull()
        val answered = result?.optBoolean("ok") == true && result.optString("status") == "answered"
        val ids = mutableListOf<String>()
        var freeText = false
        val answers = result?.optJSONArray("answers")
        // A runtime consensus card always contains exactly one single-choice question.
        // Reject partial/malformed envelopes instead of extracting one valid-looking id.
        if (answers?.length() != 1) freeText = true
        for (i in 0 until (answers?.length() ?: 0)) {
            val answer = answers?.optJSONObject(i)
            if (answer == null) { freeText = true; continue }
            if (answer.optString("note").isNotBlank()) freeText = true
            val choices = answer.optJSONArray("choices")
            if (choices?.length() != 1) freeText = true
            for (j in 0 until (choices?.length() ?: 0)) {
                val choice = choices?.optJSONObject(j)
                if (choice == null) { freeText = true; continue }
                // AgentQuestionCodec.resultJson uses selected_option.id, not the tool arguments.
                val id = choice.optJSONObject("selected_option")?.optString("id").orEmpty()
                if (choice.optString("status") != "answered" || choice.optString("kind") != "option" ||
                    choice.optString("note").isNotBlank() || choice.optString("other_text").isNotBlank()) {
                    freeText = true
                }
                if (id.isBlank()) freeText = true else ids += id
            }
        }
        session.answered(callId, answered, ids, freeText)
    }
}
