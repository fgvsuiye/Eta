package io.github.mangi.eta.ui.markdown.rich

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.question.ChoiceDraft
import io.github.mangi.eta.agent.question.LiveQuestions
import io.github.mangi.eta.agent.question.QuestionRound
import io.github.mangi.eta.ui.components.chat.chatComposerPanel
import kotlinx.coroutines.flow.update
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.theme.MiuixTheme

// 主题按钮色在小字号、带色底的标签上对比度偏低。只调前景，不改变控件填充色。
@Composable
internal fun questionAccentInk(): Color {
    val colors = MiuixTheme.colorScheme
    val amount = if (colors.surface.luminance() < 0.5f) 0.38f else 0.30f
    return colors.onSurface.copy(alpha = amount).compositeOver(colors.primary)
}

@Composable
internal fun LiveQuestionCard(round: QuestionRound, onStop: () -> Unit, backdrop: Backdrop?) {
    // 页签和收起状态仅属于这次提问。答案仍归 round，切换会话不会丢失。
    key(round.items.first().request.questionId) {
        val answers by round.drafts.collectAsStateWithLifecycle()
        var current by rememberSaveable { mutableIntStateOf(answers.indexOfFirst { !it.answered }.coerceAtLeast(0)) }
        var folded by rememberSaveable { mutableStateOf(false) }
        val item = round.items[current]
        val request = item.request
        val title = remember(request) { questionHeading(request.title, current + 1) }
        val focus = LocalFocusManager.current
        val height = LocalConfiguration.current.screenHeightDp.dp
        val maxHeight = (height * 0.60f).coerceIn(320.dp, 600.dp)
        val done = answers.count { it.answered }
        val ready = done == answers.size
        val next = answers.nextUnanswered(current)
        val hasRecommendations = round.items.any { it.request.recommendedOptionId != null }
        val canFill = round.items.indices.any { !answers[it].answered && round.items[it].request.recommendedOptionId != null }

        fun showPage(index: Int) {
            focus.clearFocus(force = true)
            current = index
        }
        LaunchedEffect(round) { focus.clearFocus(force = true) }

        BoxWithConstraints(Modifier.fillMaxWidth().heightIn(max = maxHeight).chatComposerPanel(backdrop)) {
            // 横屏或分屏弹出键盘后，给编辑器留出空间，极矮窗口允许整个面板滚动。
            val compact = this.maxHeight < 210.dp
            val panelScroll = rememberScrollState()
            Column(
                Modifier.fillMaxWidth()
                    .then(if (compact) Modifier.verticalScroll(panelScroll) else Modifier)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                QuestionHeader(
                    title = title,
                    answers = answers,
                    current = current,
                    done = done,
                    folded = folded,
                    onPage = ::showPage,
                    onFold = {
                        focus.clearFocus(force = true)
                        folded = !folded
                    },
                    onStop = {
                        focus.clearFocus(force = true)
                        onStop()
                    },
                )
                if (folded) return@Column
                // 回调捕获所展示的页，离开时输入法的最后一次回写不能落到下一题。
                val index = current
                key(request.questionId) {
                    fun edit(transform: (ChoiceDraft) -> ChoiceDraft) {
                        round.drafts.update { old -> old.toMutableList().apply { set(index, transform(old[index])) } }
                    }
                    if (compact) LaunchedEffect(request.questionId) { panelScroll.scrollTo(0) }
                    QuestionPage(
                        item = item,
                        title = title,
                        draft = answers[index],
                        onOption = { id -> edit { it.toggleOption(id, item.multi) } },
                        onText = { text -> edit { it.copy(text = text) } },
                        modifier = if (compact) Modifier else Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                    )
                }
                QuestionActions(
                    multiplePages = answers.size > 1,
                    hasRecommendations = hasRecommendations,
                    canFill = canFill,
                    submit = next == null,
                    enabled = answers[index].answered,
                    onFill = {
                        focus.clearFocus(force = true)
                        round.drafts.update { it.fillRecommendations(round.items) }
                    },
                    onContinue = {
                        if (next != null) showPage(next)
                        else if (ready) {
                            focus.clearFocus(force = true)
                            LiveQuestions.submit(round, round.drafts.value)
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun QuestionHeader(
    title: String,
    answers: List<ChoiceDraft>,
    current: Int,
    done: Int,
    folded: Boolean,
    onPage: (Int) -> Unit,
    onFold: () -> Unit,
    onStop: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val ink = colors.onSurface
    val rotation by animateFloatAsState(if (folded) 180f else 0f, tween(180), label = "question_fold")
    val foldLabel = stringResource(if (folded) R.string.live_question_expand else R.string.live_question_collapse)
    val progress = stringResource(R.string.live_question_answered, done, answers.size)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (folded || answers.size == 1) {
            Row(
                modifier = Modifier.weight(1f).heightIn(min = 44.dp).clip(CircleShape)
                    .clickable(onClickLabel = foldLabel, role = Role.Button, onClick = onFold)
                    .padding(horizontal = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Outlined.ChatBubbleOutline, null, Modifier.size(17.dp), tint = questionAccentInk())
                Text(
                    text = if (folded) title else stringResource(R.string.tool_ask_user),
                    fontSize = 14.sp, fontWeight = FontWeight.Medium, color = ink,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                )
            }
        } else {
            QuestionTabs(answers, current, onPage, Modifier.weight(1f))
        }
        if (answers.size > 1 || folded) {
            val narrow = LocalConfiguration.current.screenWidthDp / LocalDensity.current.fontScale < 340f
            Text(
                text = if (narrow) "$done/${answers.size}" else progress,
                fontSize = 12.sp, color = ink.copy(alpha = 0.66f), maxLines = 1,
                modifier = Modifier.padding(start = 8.dp).semantics { if (narrow) stateDescription = progress },
            )
        }
        Box(Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onFold), Alignment.Center) {
            Icon(Icons.Rounded.KeyboardArrowDown, foldLabel, Modifier.size(22.dp).graphicsLayer { rotationZ = rotation }, tint = ink.copy(alpha = 0.7f))
        }
        Box(Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onStop), Alignment.Center) {
            Box(Modifier.size(30.dp).background(ink.copy(alpha = 0.08f), CircleShape), Alignment.Center) {
                Icon(Icons.Rounded.Stop, stringResource(R.string.live_question_stop), Modifier.size(18.dp), tint = ink)
            }
        }
    }
}

@Composable
private fun QuestionTabs(answers: List<ChoiceDraft>, current: Int, onPage: (Int) -> Unit, modifier: Modifier) {
    val colors = MiuixTheme.colorScheme
    val accent = questionAccentInk()
    val tabs = rememberLazyListState(initialFirstVisibleItemIndex = (current - 1).coerceAtLeast(0))
    LaunchedEffect(current, answers[current].answered) {
        val layout = tabs.layoutInfo
        if (layout.visibleItemsInfo.none { it.index == current && it.offset >= 0 && it.offset + it.size <= layout.viewportEndOffset }) {
            tabs.animateScrollToItem(current)
        }
    }
    LazyRow(state = tabs, modifier = modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        items(answers.size) { index ->
            val active = index == current
            val answered = answers[index].answered
            val tint = if (active) accent else colors.onSurface.copy(alpha = 0.68f)
            val state = stringResource(if (answered) R.string.live_question_done else R.string.live_question_pending)
            Box(
                Modifier.heightIn(min = 44.dp).widthIn(min = 46.dp).clip(CircleShape)
                    .semantics { stateDescription = state }
                    .selectable(active, role = Role.Tab, onClick = { onPage(index) }),
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    modifier = Modifier.background(
                        if (active) colors.primary.copy(alpha = 0.13f) else colors.onSurface.copy(alpha = 0.05f), CircleShape,
                    ).padding(horizontal = 11.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text("Q${index + 1}", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = tint)
                    if (answered) Icon(Icons.Rounded.Check, null, Modifier.size(14.dp), tint = accent)
                }
            }
        }
    }
}
