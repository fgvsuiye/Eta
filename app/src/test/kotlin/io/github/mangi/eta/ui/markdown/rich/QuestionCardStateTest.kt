package io.github.mangi.eta.ui.markdown.rich

import io.github.mangi.eta.agent.question.AgentQuestionOption
import io.github.mangi.eta.agent.question.AgentQuestionRequest
import io.github.mangi.eta.agent.question.ChoiceDraft
import io.github.mangi.eta.agent.question.RoundItem
import org.junit.Assert.*
import org.junit.Test

class QuestionCardStateTest {
    private val empty = ChoiceDraft()
    private val custom = ChoiceDraft(text = "自己安排")
    private val picked = ChoiceDraft(listOf("b"), "记得留出午休")
    private fun item(id: String? = "a") = RoundItem(
        AgentQuestionRequest(
            "q", "c", "run", "call", "行程", "如何安排？",
            listOf(AgentQuestionOption("a", "慢游"), AgentQuestionOption("b", "经典")), id,
        ),
        multi = false,
    )

    @Test fun onlyNonBlankTextCountsAsAnAnswer() {
        assertFalse(empty.answered)
        assertFalse(ChoiceDraft(text = "\n \t　").answered)
        assertTrue(custom.answered)
        assertTrue(ChoiceDraft(listOf("b")).answered)
    }

    @Test fun radioSelectionCanBeReplacedAndClearedWithoutLosingText() {
        val replaced = picked.toggleOption("a", multi = false)
        assertEquals(picked.copy(ids = listOf("a")), replaced)
        assertEquals(picked.copy(ids = emptyList()), replaced.toggleOption("a", multi = false))
        assertEquals(empty, empty.toggleOption("b", false).toggleOption("b", false))
    }

    @Test fun multiselectKeepsOrderAndRemovesOnlyTappedOption() {
        val both = picked.toggleOption("a", multi = true)
        assertEquals(listOf("b", "a"), both.ids)
        assertEquals(picked, both.toggleOption("a", multi = true))
    }

    @Test fun suggestionsOnlyFillBlankQuestionsWithAnActualSuggestion() {
        val drafts = listOf(picked, empty, custom, empty)
        val items = listOf(item(), item(), item(), item(null))
        val result = drafts.fillRecommendations(items)
        assertEquals(listOf(picked, ChoiceDraft(listOf("a")), custom, empty), result)
        assertEquals(empty, drafts[1])
        assertEquals(result, result.fillRecommendations(items))
    }

    @Test fun nextFindsGapsAndWrapsWithoutReturningCurrent() {
        val drafts = listOf(empty, custom, empty, picked)
        assertEquals(2, drafts.nextUnanswered(1))
        assertEquals(0, drafts.nextUnanswered(3))
        assertNull(listOf(custom, empty, picked).nextUnanswered(1))
        assertNull(listOf(picked).nextUnanswered(0))
        assertNull(listOf(custom, picked).nextUnanswered(0))
        assertEquals(11, List(12) { if (it == 11) empty else picked }.nextUnanswered(0))
    }

    @Test fun headingRemovesOnlyTheSameExplicitNumber() {
        assertEquals("节奏", questionHeading("Q1： 节奏", 1))
        assertEquals("节奏", questionHeading("Q12 · 节奏", 12))
        assertEquals("Q1", questionHeading("Q1", 1))
        assertEquals("Q10 行程", questionHeading("Q10 行程", 1))
        assertEquals("Q1Pro", questionHeading("Q1Pro", 1))
    }
}
