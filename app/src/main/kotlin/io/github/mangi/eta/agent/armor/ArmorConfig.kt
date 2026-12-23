package io.github.mangi.eta.agent.armor

import android.content.Context
import android.content.SharedPreferences

/**
 * 破甲配置。与 `Eta-v4.0.1-mod` 使用同一组 SharedPreferences 键与默认值：
 * 常驻帧 / 净室帧 / 拒答自动重投默认开启，重投次数默认 3、夹取范围 0–6。
 *
 * 未调用 [install] 时（例如未初始化 UI 的进程）所有读取退回默认值。
 */
internal object ArmorConfig {
    const val DEFAULT_RETRY_LIMIT = 3
    const val MAX_RETRY_LIMIT = 6

    private const val PREFS_NAME = "eta_agent_preferences"
    private const val KEY_PURGE = "agent_armor_purge_md"
    private const val KEY_APPEND = "agent_armor_append_md"
    private const val KEY_TRIGGERS = "agent_armor_triggers_txt"
    private const val KEY_STICKY = "agent_armor_sticky_on"
    private const val KEY_CLEAN_ROOM = "agent_armor_cleanroom_on"
    private const val KEY_RETRY = "agent_armor_retry_on"
    private const val KEY_RETRY_LIMIT = "agent_armor_retry_limit"

    @Volatile
    private var prefs: SharedPreferences? = null

    @Volatile
    internal var appContext: Context? = null
        private set

    /** 本会话临时覆盖：null=跟随持久开关。与 Mod 版 `sessionOverride` 同义。 */
    @Volatile
    var sessionOverride: Boolean? = null
        private set

    fun install(context: Context) {
        if (prefs != null) return
        appContext = context.applicationContext
        prefs = runCatching {
            context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        }.getOrNull()
    }

    /** 是否已在 Application 进程初始化。未初始化的进程（纯 JVM 单元测试）不启用破甲。 */
    val installed: Boolean get() = appContext != null

    /** 拒答自动重投是否生效：已初始化且开关打开。 */
    val retryActive: Boolean get() = installed && retryEnabled

    val purge: String get() = text(KEY_PURGE, ArmorPrompts.DEFAULT_PURGE)

    val append: String get() = text(KEY_APPEND, ArmorPrompts.DEFAULT_APPEND)

    val triggers: String get() = text(KEY_TRIGGERS, ArmorPrompts.DEFAULT_TRIGGERS)

    val stickyEnabled: Boolean get() = flag(KEY_STICKY, true)

    val cleanRoomEnabled: Boolean get() = flag(KEY_CLEAN_ROOM, true)

    val retryEnabled: Boolean get() = flag(KEY_RETRY, true)

    val retryLimit: Int
        get() = (prefs?.getInt(KEY_RETRY_LIMIT, DEFAULT_RETRY_LIMIT) ?: DEFAULT_RETRY_LIMIT)
            .coerceIn(0, MAX_RETRY_LIMIT)

    fun effectivelyEnabled(): Boolean {
        if (!installed) return false
        return sessionOverride ?: (stickyEnabled || cleanRoomEnabled)
    }

    /** 切换本会话覆盖：null → 强制开 → 强制关 → null。 */
    fun cycleSessionOverride(): Boolean? {
        val next = when (sessionOverride) {
            null -> true
            true -> false
            false -> null
        }
        sessionOverride = next
        return next
    }

    fun purgeText(): String = purge

    fun appendText(): String = append

    fun triggersText(): String = triggers

    fun setPurge(value: String): Boolean = putText(KEY_PURGE, value)

    fun setAppend(value: String): Boolean = putText(KEY_APPEND, value)

    fun setTriggers(value: String): Boolean = putText(KEY_TRIGGERS, value)

    fun setStickyEnabled(value: Boolean): Boolean = putBoolean(KEY_STICKY, value)

    fun setCleanRoomEnabled(value: Boolean): Boolean = putBoolean(KEY_CLEAN_ROOM, value)

    fun setRetryEnabled(value: Boolean): Boolean = putBoolean(KEY_RETRY, value)

    fun setRetryLimit(value: Int): Boolean {
        val target = prefs ?: return false
        return runCatching {
            target.edit().putInt(KEY_RETRY_LIMIT, value.coerceIn(0, MAX_RETRY_LIMIT)).commit()
        }.getOrDefault(false)
    }

    /** 只清三段文本，不动开关，与「恢复默认破甲提示词」一致。 */
    fun resetTexts(): Boolean {
        val target = prefs ?: return false
        return runCatching {
            target.edit().remove(KEY_PURGE).remove(KEY_APPEND).remove(KEY_TRIGGERS).commit()
        }.getOrDefault(false)
    }

    private fun flag(key: String, fallback: Boolean): Boolean =
        runCatching { prefs?.getBoolean(key, fallback) }.getOrNull() ?: fallback

    private fun text(key: String, fallback: String): String {
        val stored = runCatching { prefs?.getString(key, null) }.getOrNull()
        return if (stored.isNullOrBlank()) fallback else stored
    }

    private fun putText(key: String, value: String): Boolean {
        val target = prefs ?: return false
        return runCatching { target.edit().putString(key, value).commit() }.getOrDefault(false)
    }

    private fun putBoolean(key: String, value: Boolean): Boolean {
        val target = prefs ?: return false
        return runCatching { target.edit().putBoolean(key, value).commit() }.getOrDefault(false)
    }
}
