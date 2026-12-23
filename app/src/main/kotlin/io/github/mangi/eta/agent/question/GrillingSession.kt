package io.github.mangi.eta.agent.question

import io.github.mangi.eta.agent.tool.AgentConsolidatedTools
import java.util.Locale

/** Per-run state machine. No singleton, Android or model dependency; only user input changes consent. */
internal class GrillingSession(
    initial: Phase = Phase.OFF,
    private val save: (Phase) -> Unit = {},
    private val ownsRun: () -> Boolean = { true },
) {
    enum class Phase { OFF, INTERVIEWING, PAUSED, APPROVED }
    enum class Intent { NONE, START, EXIT }
    var phase: Phase = initial
        private set
    private var consensusCallId: String? = null
    val active: Boolean get() = phase == Phase.INTERVIEWING || phase == Phase.PAUSED
    val needsConsensus: Boolean get() = ownsRun() && phase == Phase.INTERVIEWING

    fun userMessage(text: String) {
        if (!ownsRun()) return
        when (intent(text)) {
            Intent.EXIT -> change(Phase.OFF)
            Intent.START -> change(Phase.INTERVIEWING)
            // A paused interview must not capture an unrelated next task.
            // Only an explicit START/continue command resumes its questions.
            Intent.NONE -> if (phase == Phase.PAUSED) change(Phase.OFF)
        }
    }

    fun beginConsensus(callId: String) { if (ownsRun()) consensusCallId = callId }

    /** Invalid, stale, free-form and timed-out answers can never approve execution. */
    fun answered(callId: String, answered: Boolean, choiceIds: List<String>, hasFreeText: Boolean) {
        if (!ownsRun() || !active) return
        if (!answered) {
            consensusCallId = null
            change(Phase.PAUSED)
            return
        }
        if (callId != consensusCallId) return
        consensusCallId = null
        when {
            // A unique STOP remains a stop even when the user explains why.
            choiceIds == listOf(STOP) -> change(Phase.PAUSED)
            hasFreeText -> change(Phase.INTERVIEWING)
            choiceIds == listOf(CONFIRM) -> change(Phase.APPROVED)
            else -> change(Phase.INTERVIEWING)
        }
    }

    fun finish(success: Boolean) {
        if (!ownsRun()) return
        consensusCallId = null
        when {
            phase == Phase.APPROVED -> change(if (success) Phase.OFF else Phase.PAUSED)
            phase == Phase.INTERVIEWING -> change(Phase.PAUSED)
        }
    }

    fun allowsTool(name: String, argsJson: String = "{}"): Boolean {
        if (!ownsRun()) return false
        if (!active) return true
        // Resolve the same selector as execution; a container name is not itself read-only.
        val resolved = AgentConsolidatedTools.resolveName(name, argsJson) ?: return false
        return resolved in FACT_TOOLS && !(phase == Phase.PAUSED && resolved == "ask_user")
    }

    private fun change(next: Phase) {
        consensusCallId = null
        phase = next
        save(next)
    }

    companion object {
        const val CONFIRM = "grilling_confirm"
        const val REVISE = "grilling_revise"
        const val STOP = "grilling_stop"

        fun restore(raw: String?): Phase {
            val phase = runCatching { Phase.valueOf(raw.orEmpty()) }.getOrDefault(Phase.OFF)
            return if (phase == Phase.APPROVED) Phase.PAUSED else phase
        }

        // Commands, not mere mentions, quoted samples, filenames or questions about the feature.
        fun intent(text: String): Intent {
            val command = text.trim().lowercase(Locale.ROOT)
                .removePrefix("请").removePrefix("帮我").trim()
            if (Regex("^(?:直接(?:执行|做)(?:这个方案|该方案|推荐方案)?(?:吧)?|别问了|不用问了|不要再问了)[，,:：\\s]*(?:是什么|是什么意思|是什麼|什么意思|什麼意思|怎么|如何|意味着|有什么含义)")
                    .containsMatchIn(command)) return Intent.NONE
            if (Regex("^(?:/grilling\\s+(?:off|skip|exit)|(?:跳过|退出|结束|停止|不用|不要)(?:grilling|访谈|需求访谈|拷问|追问)|(?:别问了|不用问了|不要再问了)(?:[，,、\\s]*(?:直接(?:执行|做)(?:这个方案|该方案|推荐方案)?|按推荐方案(?:执行|做))(?:吧)?)?|直接(?:执行|做)(?:这个方案|该方案|推荐方案)?(?:吧)?)(?:[，。！!,:：\\s].*)?$")
                    .matches(command)) return Intent.EXIT
            if (Regex("^grilling\\s*(?:是什么|是什么意思|是什麼|怎么|如何|能不能|能否|what|how|means?\\b|is\\b)")
                    .containsMatchIn(command)) return Intent.NONE
            if (Regex("^(?:拷问我|先问清楚|先问我)").containsMatchIn(command) ||
                Regex("^(?:/grilling(?:\\s+on)?|grilling|grill me|需求访谈|先做需求访谈|开启访谈|开始访谈|继续访谈)(?=$|[，。！!,:：\\s])")
                    .containsMatchIn(command)) return Intent.START
            return Intent.NONE
        }

        fun isBuiltinSkill(id: String): Boolean {
            val normalized = id.trim().replace('\\', '/').trimEnd('/')
            val leaf = normalized.substringAfterLast('/')
            val name = if (leaf.equals("SKILL.md", ignoreCase = true)) {
                normalized.substringBeforeLast('/', "").substringAfterLast('/')
            } else leaf
            return name.equals("grilling", ignoreCase = true)
        }

        // Explicit conservative allowlist: terminal/browser/subagent/MCP may mutate state and cannot
        // be classified read-only from their name. They become available after consensus or skip.
        private val FACT_TOOLS = setOf(
            "ask_user", "get_current_context", "read_file", "stat_file", "list_directory",
            "glob_files", "grep_files", "read_image", "conversation_history", "memory_get",
            "character_memory_get", "web_search", "fetch_url", "search_apps", "device_status",
            "network_info", "get_setting", "get_device_state", "inspect_app", "runtime_inspect", "get_logcat",
            "search_notification_history", "recent_notifications", "recent_app_activity",
            "app_usage_summary", "get_current_location", "get_device_environment",
            "list_alarms", "list_active_timers", "list_calendars", "search_calendar_events",
            "search_contacts", "search_call_history", "search_messages", "search_notes",
            "search_files", "search_downloads", "search_media", "search_audio", "search_recordings",
            "search_system_memories", "search_saved_places", "get_health_summary", "release_gui",
            "skills_list", "skills_read", "skills_read_resource", "update_task_list",
            "read_personal_item", "read_calendar_event", "read_note",
        ) + listOf(
            AgentConsolidatedTools.DEVICE_INFO,
            AgentConsolidatedTools.PERSONAL_SEARCH,
            AgentConsolidatedTools.PERSONAL_ACTIVITY,
        ).flatMap { it.legacyNames }

        const val GUIDANCE = """内置需求访谈机制（不依赖 grilling Skill，不调用 skills_read 加载该技能）：
用户显式要求 grilling／拷问我／需求访谈／先问清楚时进入访谈；普通明确任务直接执行，不强制访谈。
访谈维护设计决策树：先自行用只读工具查事实；每轮把所有前置已满足且相互独立的决策合并到一次 ask_user，推荐选项必须写理由，不预选、不重复已答题。回答后再推进依赖题。只问决策，不把能查的事实交给用户。
访谈中运行时阻止修改和有副作用的工具。终端、浏览器交互、子智能体和未知 MCP 工具无法证明只读，也要等确认；改用已公开只读工具。
问题已充分解决时返回完整共识摘要，运行时会自动追加最终确认卡片；不要自己伪造确认卡片或把普通答案当同意。用户确认才执行，修改意见回到访谈，暂停或超时只总结停止，不再追问。用户说“跳过访谈／退出访谈／别问了／直接执行”立即退出机制。"""
    }
}
