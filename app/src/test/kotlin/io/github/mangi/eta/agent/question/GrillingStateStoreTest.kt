package io.github.mangi.eta.agent.question

import java.security.MessageDigest
import org.junit.Assert.*
import org.junit.Test

class GrillingStateStoreTest {
    private class MemoryPersistence : GrillingStateStore.Persistence {
        val values = mutableMapOf<String, String>()
        override fun read(key: String): String? = values[key]
        override fun write(values: Map<String, String>) { this.values.putAll(values) }
    }
    private fun key(conversation: String) = MessageDigest.getInstance("SHA-256")
        .digest(conversation.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    @Test fun conversationStateSurvivesReopenButDoesNotLeakBetweenConversations() {
        val storage = MemoryPersistence()
        val first = GrillingStateStore.open("one", "run-1", storage)
        first.userMessage("grilling")
        val other = GrillingStateStore.open("two", "run-2", storage)
        assertEquals(GrillingSession.Phase.OFF, other.phase)
        val recovered = GrillingStateStore.open("one", "run-3", storage)
        assertEquals(GrillingSession.Phase.INTERVIEWING, recovered.phase)
        assertFalse(recovered.allowsTool("write_file"))
        first.userMessage("退出访谈")
        first.finish(false)
        assertEquals("INTERVIEWING", storage.values[key("one")])
        assertFalse(first.allowsTool("read_file"))
        recovered.userMessage("退出访谈")
        assertEquals("OFF", storage.values[key("one")])
    }

    @Test fun sameRunIdStillGetsFreshOwnerAndLateConsentCannotAuthorize() {
        val storage = MemoryPersistence()
        val old = GrillingStateStore.open("c", "same-run", storage)
        old.userMessage("grilling")
        old.beginConsensus("card")
        val current = GrillingStateStore.open("c", "same-run", storage)
        old.answered("card", true, listOf(GrillingSession.CONFIRM), false)
        assertFalse(old.allowsTool("write_file"))
        assertFalse(old.needsConsensus)
        assertEquals(GrillingSession.Phase.INTERVIEWING, current.phase)
        assertEquals("INTERVIEWING", storage.values[key("c")])
        current.beginConsensus("current")
        current.answered("current", true, listOf(GrillingSession.CONFIRM), false)
        assertTrue(current.allowsTool("write_file"))
        old.finish(false)
        assertEquals("APPROVED", storage.values[key("c")])
    }

    @Test fun previousBarePhaseFormatIsCompatibleAndApprovalIsNeverRestored() {
        for ((persisted, expected) in listOf(
            "INTERVIEWING" to GrillingSession.Phase.INTERVIEWING,
            "PAUSED" to GrillingSession.Phase.PAUSED,
            "APPROVED" to GrillingSession.Phase.PAUSED,
            "unknown-future-format" to GrillingSession.Phase.OFF,
        )) {
            val storage = MemoryPersistence()
            storage.values[key("c")] = persisted
            val recovered = GrillingStateStore.open("c", "restarted", storage)
            assertEquals(expected, recovered.phase)
            assertEquals(expected.name, storage.values[key("c")])
        }
    }
}
