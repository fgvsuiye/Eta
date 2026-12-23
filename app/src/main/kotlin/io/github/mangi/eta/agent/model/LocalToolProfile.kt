package io.github.mangi.eta.agent.model

import org.json.JSONObject

/**
 * 「工具档」：控制发给模型的工具 schema 与系统提示体量。
 * - 正常档为原样发送（默认）；
 * - 纯聊天档完全不声明工具，适合只支持对话的模型；
 * - 其余三档用于适配上下文较小的本地模型；
 * - 代码排障／手机操作为任务档（Time-IU 移植）：按工具名白名单收窄下一轮可用工具，
 *   只影响请求内容，不改变已有授权或服务商配置。
 */
internal enum class LocalToolProfile(val id: String, private val toolNames: Set<String>? = null) {
    /** 正常：工具与描述原样发送，不做任何压缩。 */
    FULL("full"),

    /** 开发：只留开发链路工具（终端／文件／GUI／日志／记忆），手机个人数据类工具不发送。 */
    DEV("dev"),

    /** 纯聊天：不发送任何工具定义，只做对话（仍可接收图片）。 */
    CHAT("chat", emptySet()),

    /** 轻度：工具全留，只压缩描述文字。 */
    LIGHT("light"),

    /** 标准：只留核心工具，设备／技能／任务／浏览器等长尾工具不发送。 */
    STANDARD("standard"),

    /** 极简：只留最小工具集，最省 token。 */
    MINIMAL("minimal"),

    /** 代码排障（任务档）：终端、文件、日志、搜索与网络查档。 */
    CODE("task-code", setOf(
        "get_current_context", "ask_user", "terminal", "terminal_job", "get_logcat",
        "read_file", "stat_file", "list_directory", "grep_files", "glob_files", "search_files",
        "edit_file", "write_file", "web_search", "fetch_url", "conversation_history",
    )),

    /** 手机操作（任务档）：GUI、系统开关、媒体、闹钟日历与便签。 */
    PHONE("task-phone", setOf(
        "get_current_context", "ask_user", "search_apps", "launch_app", "open_uri",
        "observe_screen", "release_gui", "present_to_user", "tap_element", "tap_area", "tap",
        "long_press_element", "long_press", "scroll_element", "scroll", "swipe", "type_text",
        "press_key", "wait_for_text", "wait_for_package", "wait",
        "device_status", "network_info", "get_device_state", "set_device_state",
        "set_brightness", "set_volume", "get_flashlight", "set_flashlight", "media_control",
        "set_alarm", "list_alarms", "set_timer", "conversation_history", "list_calendars", "create_calendar_event",
        "search_calendar_events", "create_note", "search_notes", "get_logcat", "read_file", "search_files",
    ));

    /** 任务档（CODE／PHONE）只在工具目录层收窄请求，不改变请求体其它字段。 */
    val isTaskTemplate: Boolean get() = this == CODE || this == PHONE

    /** 任务档按工具名白名单放行；其余档全放行。 */
    fun allows(name: String): Boolean = toolNames == null || name in toolNames

    /** Hosted provider search stays as configured. Arbitrary custom local tool declarations do not
     * replace the template's filtered catalog for this request; saved provider settings are untouched. */
    fun requestConfig(config: io.github.mangi.eta.agent.model.provider.AgentModelClient.ModelConfig): io.github.mangi.eta.agent.model.provider.AgentModelClient.ModelConfig {
        if (!isTaskTemplate) return config
        return config.copy(
            extraBodyJson = config.extraBodyJson.takeIf(String::isNotBlank)?.let { raw ->
                JSONObject(raw).apply { protectedToolKeys.forEach { remove(it) } }.toString()
            }.orEmpty(),
            customBody = config.customBody.filterNot { it.key in protectedToolKeys },
        )
    }

    /** 自动降档顺序：正常 → 轻度 → 标准 → 极简；开发档降到标准档仍保留终端／文件。纯聊天档不带工具，无需降档。任务档不参与自动降档。 */
    fun leaner(): LocalToolProfile? = when (this) {
        FULL -> LIGHT
        DEV -> STANDARD
        LIGHT -> STANDARD
        STANDARD -> MINIMAL
        MINIMAL, CHAT, CODE, PHONE -> null
    }

    companion object {
        private val protectedToolKeys = setOf("tools", "tool_choice", "toolConfig", "tool_config", "toolChoice",
            "functions", "function_call", "parallel_tool_calls")
        /** Legacy/unknown IDs still mean FULL, not an implicit template selection. */
        fun fromId(id: String?): LocalToolProfile =
            entries.firstOrNull { it.id == id } ?: FULL
    }
}
