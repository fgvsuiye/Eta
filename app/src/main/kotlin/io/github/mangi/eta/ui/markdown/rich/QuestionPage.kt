package io.github.mangi.eta.ui.markdown.rich

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.question.AgentQuestionCodec
import io.github.mangi.eta.agent.question.AgentQuestionOption
import io.github.mangi.eta.agent.question.ChoiceDraft
import io.github.mangi.eta.agent.question.RoundItem
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun QuestionPage(
    item: RoundItem,
    title: String,
    draft: ChoiceDraft,
    onOption: (String) -> Unit,
    onText: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val request = item.request
    val ink = MiuixTheme.colorScheme.onSurface
    val kind = stringResource(if (item.multi) R.string.live_question_multiple else R.string.live_question_single)
    Column(modifier.fillMaxWidth().padding(top = 9.dp, bottom = 4.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = if (title == request.question) kind else "$title  ·  $kind",
                fontSize = 13.sp, lineHeight = 18.sp, color = ink.copy(alpha = 0.67f),
                modifier = Modifier.weight(1f),
            )
            if (item.multi && draft.ids.isNotEmpty()) {
                Text(stringResource(R.string.rich_ui_selected_count, draft.ids.size), color = questionAccentInk(), fontSize = 12.sp)
            }
        }
        Text(
            text = request.question,
            style = MiuixTheme.textStyles.body1.copy(fontSize = 17.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold),
            color = ink,
            modifier = Modifier.padding(start = 6.dp, end = 6.dp, top = 7.dp, bottom = 14.dp).semantics { heading() },
        )
        Column(
            modifier = if (item.multi) Modifier else Modifier.selectableGroup(),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            request.options.forEach { option ->
                key(option.id) {
                    QuestionOption(
                        option = option,
                        selected = option.id in draft.ids,
                        recommended = option.id == request.recommendedOptionId,
                        multi = item.multi,
                        onClick = { onOption(option.id) },
                    )
                }
            }
        }
        Spacer(Modifier.height(9.dp))
        AnswerField(draft, onText)
    }
}

@Composable
private fun QuestionOption(
    option: AgentQuestionOption,
    selected: Boolean,
    recommended: Boolean,
    multi: Boolean,
    onClick: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val ink = colors.onSurface
    val shape = RoundedCornerShape(15.dp)
    val fill by animateColorAsState(
        if (selected) colors.primary.copy(alpha = 0.11f) else ink.copy(alpha = 0.045f),
        tween(140), label = "option_fill",
    )
    val outline by animateColorAsState(
        if (selected) colors.primary.copy(alpha = 0.55f) else Color.Transparent,
        tween(140), label = "option_outline",
    )
    val action = if (multi) {
        Modifier.toggleable(selected, role = Role.Checkbox, onValueChange = { onClick() })
    } else {
        Modifier.selectable(selected, role = Role.RadioButton, onClick = onClick)
    }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 50.dp).clip(shape).background(fill).border(1.dp, outline, shape)
            .then(action).padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Text(
                    option.label, fontWeight = FontWeight.Medium, color = ink,
                    fontSize = 15.sp, lineHeight = 21.sp, modifier = Modifier.weight(1f, fill = false),
                )
                if (recommended) {
                    Text(
                        stringResource(R.string.live_question_recommended),
                        fontSize = 11.sp, lineHeight = 15.sp, fontWeight = FontWeight.Medium, color = questionAccentInk(),
                        modifier = Modifier.background(colors.primary.copy(alpha = 0.10f), RoundedCornerShape(6.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
            if (option.description.isNotBlank()) {
                Text(option.description, color = ink.copy(alpha = 0.68f), fontSize = 13.sp, lineHeight = 19.sp)
            }
        }
        val mark = if (multi) RoundedCornerShape(6.dp) else CircleShape
        Box(
            Modifier.size(21.dp).then(
                if (selected) Modifier.background(colors.primary, mark)
                else Modifier.border(1.5.dp, ink.copy(alpha = 0.29f), mark),
            ),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) Icon(Icons.Rounded.Check, null, Modifier.size(16.dp), tint = colors.onPrimary)
        }
    }
}

@Composable
private fun AnswerField(draft: ChoiceDraft, onText: (String) -> Unit) {
    val colors = MiuixTheme.colorScheme
    var focused by remember { mutableStateOf(false) }
    val hint = stringResource(if (draft.ids.isEmpty()) R.string.live_question_own else R.string.live_question_note)
    val limit = AgentQuestionCodec.MAX_OTHER_TEXT_CHARS
    val style = MiuixTheme.textStyles.body2.copy(fontSize = 14.sp, lineHeight = 20.sp, color = colors.onSurface)
    val shape = RoundedCornerShape(15.dp)
    BasicTextField(
        value = draft.text,
        onValueChange = { if (it.length <= limit) onText(it) },
        modifier = Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused }
            .semantics { contentDescription = hint }
            .border(1.dp, if (focused) colors.primary else colors.onSurface.copy(alpha = 0.13f), shape),
        cursorBrush = SolidColor(colors.primary),
        maxLines = 4,
        textStyle = style,
        decorationBox = { editor ->
            Row(
                Modifier.heightIn(min = 46.dp).padding(horizontal = 13.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Rounded.EditNote, null, Modifier.size(20.dp), tint = if (focused) questionAccentInk() else colors.onSurface.copy(alpha = 0.55f))
                Box(Modifier.weight(1f)) {
                    if (draft.text.isEmpty()) Text(hint, style = style, color = colors.onSurface.copy(alpha = 0.57f))
                    editor()
                }
                if (draft.text.length >= limit - 100) {
                    Text("${draft.text.length}/$limit", fontSize = 11.sp, color = if (draft.text.length == limit) colors.error else colors.onSurfaceVariantSummary)
                }
            }
        },
    )
}

@Composable
internal fun QuestionActions(
    multiplePages: Boolean,
    hasRecommendations: Boolean,
    canFill: Boolean,
    submit: Boolean,
    enabled: Boolean,
    onFill: () -> Unit,
    onContinue: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val ink = colors.onSurface
    val buttonFill by animateColorAsState(if (enabled) colors.primary else ink.copy(alpha = 0.075f), tween(150), label = "question_button")
    val buttonText = if (enabled) colors.onPrimary else ink.copy(alpha = 0.5f)
    Row(
        Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (hasRecommendations) {
            val accent = if (canFill) questionAccentInk() else ink.copy(alpha = 0.45f)
            Row(
                Modifier.weight(1f).clip(CircleShape).clickable(enabled = canFill, role = Role.Button, onClick = onFill)
                    .heightIn(min = 46.dp).padding(horizontal = 4.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(16.dp), tint = accent)
                Text(
                    stringResource(if (multiplePages) R.string.live_question_fill_blank else R.string.live_question_fill),
                    fontSize = 14.sp, lineHeight = 19.sp, color = accent, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center,
                )
            }
        }
        Row(
            Modifier.weight(1.16f).clip(CircleShape).background(buttonFill)
                .clickable(enabled = enabled, role = Role.Button, onClick = onContinue)
                .heightIn(min = 46.dp).padding(horizontal = 8.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(if (submit) R.string.live_question_submit else R.string.live_question_next),
                color = buttonText, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center, modifier = Modifier.weight(1f, fill = false),
            )
            Icon(if (submit) Icons.Rounded.Check else Icons.AutoMirrored.Rounded.ArrowForward, null, Modifier.size(17.dp), tint = buttonText)
        }
    }
}
