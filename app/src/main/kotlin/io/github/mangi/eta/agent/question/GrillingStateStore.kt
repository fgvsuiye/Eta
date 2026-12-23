package io.github.mangi.eta.agent.question

import android.content.Context
import java.security.MessageDigest
import java.util.UUID

/** Conversation-scoped persisted state. Each open fences all earlier callbacks, even for the same run id. */
internal object GrillingStateStore {
    internal interface Persistence {
        fun read(key: String): String?
        /** Phase and owner are committed together before a session is returned. */
        fun write(values: Map<String, String>)
    }

    fun open(context: Context, conversationId: String, runId: String): GrillingSession {
        val prefs = context.getSharedPreferences("builtin_grilling", Context.MODE_PRIVATE)
        return open(conversationId, runId, object : Persistence {
            override fun read(key: String): String? = prefs.getString(key, null)
            override fun write(values: Map<String, String>) {
                val editor = prefs.edit()
                values.forEach { (key, value) -> editor.putString(key, value) }
                check(editor.commit()) { "内置访谈状态持久化失败" }
            }
        })
    }

    @Synchronized
    internal fun open(conversationId: String, runId: String, persistence: Persistence): GrillingSession {
        val key = MessageDigest.getInstance("SHA-256").digest(conversationId.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        // Keep the previous bare phase format; never restore APPROVED as consent for a new run.
        val restored = GrillingSession.restore(persistence.read(key))
        val ownerKey = "$key.owner"
        val owner = "$runId:${UUID.randomUUID()}"
        persistence.write(mapOf(ownerKey to owner, key to restored.name))
        fun ownsRun(): Boolean = synchronized(this) { persistence.read(ownerKey) == owner }
        return GrillingSession(
            initial = restored,
            ownsRun = ::ownsRun,
            save = { phase ->
                synchronized(this) {
                    if (persistence.read(ownerKey) == owner) persistence.write(mapOf(key to phase.name))
                }
            },
        )
    }
}
