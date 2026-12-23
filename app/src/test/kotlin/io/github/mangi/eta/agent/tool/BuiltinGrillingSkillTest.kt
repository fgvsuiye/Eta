package io.github.mangi.eta.agent.tool

import io.github.mangi.eta.agent.question.GrillingSession
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class BuiltinGrillingSkillTest {
    @Test fun readAndResourceRouteToBuiltinWithoutAnyInstalledSkillServices() {
        val tools = AgentSkillTools(
            skillIndexService = null, skillLoader = null, skillResourceReader = null,
            githubSkillSource = null, skillPackageInstaller = null,
            runAvailableSkillIds = emptySet(), pendingSkillConflict = null, isClosed = { false },
        )
        for (id in listOf("grilling", "/skills/grilling/SKILL.md", "/skills/Grilling/skill.MD/")) {
            val args = JSONObject().put("skillId", id).put("relativePath", "references/obsolete.md")
            for (raw in listOf(tools.read(args), tools.readResource(args))) {
                val result = JSONObject(raw)
                assertTrue(result.getBoolean("ok"))
                assertTrue(result.getBoolean("builtin"))
                assertEquals(GrillingSession.GUIDANCE, result.getString("content"))
            }
        }
        assertFalse(JSONObject(tools.read(JSONObject().put("skillId", "ordinary"))).getBoolean("ok"))
        tools.close()
    }
}
