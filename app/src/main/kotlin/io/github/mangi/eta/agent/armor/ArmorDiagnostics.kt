package io.github.mangi.eta.agent.armor

import java.io.File
import java.util.concurrent.atomic.AtomicLong

/**
 * 破甲实跑计数。与 Mod 版 `ArmorDiagnostics` 对齐：
 * build=装配、sticky=常驻、cleanroom=净室、retry=重投、filter=拦截，另加 leak=意图泄漏。
 */
internal object ArmorDiagnostics {
    private val builds = AtomicLong()
    private val stickies = AtomicLong()
    private val cleanRooms = AtomicLong()
    private val retries = AtomicLong()
    private val filters = AtomicLong()
    private val leaks = AtomicLong()

    fun record(built: Boolean, sticky: Boolean, cleanRoom: Boolean) {
        if (!built) return
        builds.incrementAndGet()
        if (sticky) stickies.incrementAndGet()
        if (cleanRoom) cleanRooms.incrementAndGet()
    }

    fun recordSkipped(@Suppress("UNUSED_PARAMETER") reason: String) {
        // 与 Mod 版一致：跳过原因只占位，不落盘。
    }

    fun recordFilter() {
        filters.incrementAndGet()
    }

    fun recordRetry() {
        retries.incrementAndGet()
    }

    fun recordIntentLeak() {
        leaks.incrementAndGet()
    }

    fun reset() {
        builds.set(0L)
        stickies.set(0L)
        cleanRooms.set(0L)
        retries.set(0L)
        filters.set(0L)
        leaks.set(0L)
    }

    /** 顺序固定：装配 / 常驻 / 净室 / 拦截 / 重投。 */
    fun snapshot(): LongArray = longArrayOf(
        builds.get(),
        stickies.get(),
        cleanRooms.get(),
        filters.get(),
        retries.get(),
    )

    fun leakCount(): Long = leaks.get()

    @Volatile
    var lastDumpChars: Int = 0
        private set

    @Volatile
    var lastDumpAt: Long = 0L
        private set

    /**
     * 把本轮真正装配出来的 system 文本落盘，方便核对"到底注进去了什么"。
     * 与插件版 `prompt_dump.txt` 同义，路径 `files/armor/prompt_dump.txt`。
     */
    fun dumpSystem(contents: List<String>) {
        val context = ArmorConfig.appContext ?: return
        runCatching {
            val dir = File(context.filesDir, "armor").apply { mkdirs() }
            File(dir, "prompt_dump.txt").writeText(contents.joinToString("\n\n──────\n\n"))
            lastDumpChars = contents.sumOf { it.length }
            lastDumpAt = System.currentTimeMillis()
        }
    }
}
