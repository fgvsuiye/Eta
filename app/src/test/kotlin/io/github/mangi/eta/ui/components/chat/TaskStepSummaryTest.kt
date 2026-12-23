package io.github.mangi.eta.ui.components.chat

import io.github.mangi.eta.agent.tasklist.TaskListItemSnapshot
import io.github.mangi.eta.agent.tasklist.TaskListItemStatus
import io.github.mangi.eta.agent.tasklist.TaskListItemStatus.*
import io.github.mangi.eta.agent.tasklist.TaskListSnapshot
import org.junit.Assert.*
import org.junit.Test

class TaskStepSummaryTest {
    private fun step(vararg states: TaskListItemStatus) = requireNotNull(taskStepSummary(TaskListSnapshot(
        items = states.mapIndexed { index, state -> TaskListItemSnapshot("id$index", "task$index", state) }
    )))

    @Test fun counterShowsRunningPositionEvenWhenOnlyOneStepHasFinished() {
        val active = step(COMPLETED, IN_PROGRESS, PENDING, PENDING, PENDING)
        assertEquals("2/5", active.positionLabel)
        assertEquals("task1", active.title)
        assertEquals("3/5", step(PENDING, COMPLETED, IN_PROGRESS, PENDING, PENDING).positionLabel)
    }

    @Test fun counterTracksFirstRunningAndTerminalStates() {
        assertEquals("1/2", step(IN_PROGRESS, IN_PROGRESS).positionLabel)
        assertEquals("1/1", step(PENDING).positionLabel)
        assertEquals("2/3", step(COMPLETED, FAILED, PENDING).positionLabel)
        assertEquals("5/5", step(COMPLETED, COMPLETED, COMPLETED, COMPLETED, COMPLETED).positionLabel)
        val states = Array(24) { if (it == 11) IN_PROGRESS else PENDING }
        assertEquals("12/24", step(*states).positionLabel)
    }

    @Test fun firstStepStartsAtOne() {
        val first = step(IN_PROGRESS, PENDING, PENDING)
        assertEquals(1, first.number)
        assertNull(first.previousDone)
        assertEquals(IN_PROGRESS, first.status)
    }
    @Test fun simultaneousHandoffShowsBothSteps() {
        val next = step(COMPLETED, IN_PROGRESS, PENDING)
        assertEquals(2, next.number)
        assertEquals(1, next.previousDone)
        assertEquals("task1", next.title)
        assertEquals(IN_PROGRESS, next.status)
    }
    @Test fun completionBetweenStepsIsVisible() {
        val done = step(COMPLETED, COMPLETED, PENDING)
        assertEquals(2, done.number)
        assertEquals(COMPLETED, done.status)
        assertFalse(done.allDone)
    }
    @Test fun actualPositionWinsForNonSequentialTasks() {
        assertEquals(3, step(PENDING, COMPLETED, IN_PROGRESS).number)
    }
    @Test fun failureIsNotSuccess() {
        assertEquals(FAILED, step(COMPLETED, FAILED).status)
        assertEquals(2, step(COMPLETED, FAILED, IN_PROGRESS).failed)
    }
    @Test fun completedAndPendingAreDistinct() {
        assertTrue(step(COMPLETED, COMPLETED).allDone)
        assertEquals(PENDING, step(PENDING, PENDING).status)
        assertNull(taskStepSummary(TaskListSnapshot()))
    }
}
