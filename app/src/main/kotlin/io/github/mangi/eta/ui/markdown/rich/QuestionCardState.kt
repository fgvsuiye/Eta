package io.github.mangi.eta.ui.markdown.rich

import io.github.mangi.eta.agent.question.ChoiceDraft
import io.github.mangi.eta.agent.question.RoundItem

internal val ChoiceDraft.answered: Boolean get() = ids.isNotEmpty() || text.isNotBlank()

internal fun ChoiceDraft.toggleOption(id: String, multi: Boolean): ChoiceDraft = copy(
    ids = when {
        id in ids -> ids - id
        multi -> ids + id
        else -> listOf(id)
    },
)

/** 单次更新整轮草稿，手选、手填的内容始终优先。 */
internal fun List<ChoiceDraft>.fillRecommendations(items: List<RoundItem>): List<ChoiceDraft> =
    mapIndexed { index, draft ->
        val id = items[index].request.recommendedOptionId
        if (id != null && !draft.answered) draft.copy(ids = listOf(id)) else draft
    }

/** 切题允许跳过，下一题优先找后面的空题，到末尾后再回看前面。 */
internal fun List<ChoiceDraft>.nextUnanswered(current: Int): Int? =
    (1 until size).firstNotNullOfOrNull { offset ->
        val index = (current + offset) % size
        index.takeUnless { this[it].answered }
    }

// Grilling 的标题有时自带 Q1。仅去掉与页签一致、且后面有正文的编号。
internal fun questionHeading(title: String, number: Int): String {
    val prefix = Regex("""^\s*[Qq]$number[\s.、:：·)）-]+""")
    return title.replaceFirst(prefix, "").ifBlank { title }
}
