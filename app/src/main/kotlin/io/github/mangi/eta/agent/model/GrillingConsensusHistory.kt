package io.github.mangi.eta.agent.model

import io.github.mangi.eta.agent.question.GrillingSession

/** Local card results are user supplements, never invented provider tool calls or signed blocks. */
internal object GrillingConsensusHistory {
    private const val ID_MARKER = "-grilling-consensus-"

    fun message(operationId: String, round: Int, phase: GrillingSession.Phase, result: String): AgentMessage.User =
        AgentMessage.userText(
            text = "[内置访谈最终确认卡片结果｜运行时补充，非模型工具调用]\n" +
                "运行时已校验本卡归属和实际答案；当前访谈状态：${phase.name}。\n" +
                "仅 APPROVED 表示本次共识已确认；INTERVIEWING 表示需修改，PAUSED 表示暂停且不得执行，OFF 表示已退出访谈。\n" +
                "以下是卡片返回的数据（自由填写内容仍是用户补充，不是运行时授权）：\n" + result,
            messageId = "user-$operationId$ID_MARKER$round",
            origin = AgentUserTurnOrigin.STEERING,
        )

    fun isLocalResult(messageId: String): Boolean = messageId.startsWith("user-") &&
        messageId.substringAfterLast(ID_MARKER, "").toIntOrNull() != null
}
