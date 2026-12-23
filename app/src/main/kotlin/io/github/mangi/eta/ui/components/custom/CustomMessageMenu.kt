package io.github.mangi.eta.ui.components.custom

import io.github.mangi.eta.ui.components.chat.ChatActionIcons
import top.yukonga.miuix.kmp.theme.MiuixTheme
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CallSplit
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import io.github.mangi.eta.ui.components.chat.AnswerActionButton
import top.yukonga.miuix.kmp.basic.TooltipBox

/** Both roles share one builder, one native Compose Dialog, and the same compact row metrics. */
@Suppress("DEPRECATION")
@Composable
internal fun CustomMessageActionsHost(
    messageId: String,
    text: String,
    enabled: Boolean,
    onDelete: (() -> Unit)?,
    onEdit: (() -> Unit)?,
    onRegenerate: (() -> Unit)?,
    onBranch: (() -> Unit)?,
    content: @Composable (selectionMode: Boolean, openMenu: () -> Unit, copiedSelection: (String) -> Unit) -> Unit,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    // 长按菜单跟随手指：消息行在窗口里的实时边界 + 最近一次按下的本地坐标。
    // passive 观察（Initial pass，不消费事件），与子元素的点击手势并存。
    val composer = LocalCustomComposer.current
    val speech = key(composer, messageId) { rememberCustomSpeechController(messageId, enabled) }
    val continueHandler = LocalCustomContinue.current
    val continuePending = continueHandler?.let { it.saving || it.review != null } == true
    // Reset synchronously when the message becomes unavailable, not one effect/frame later.
    // Composer + message + source isolate conversation switches and regenerated content.
    var interaction by remember(composer, messageId, text, enabled) {
        mutableStateOf(CustomMessageInteractionState())
    }
    val expanded = interaction.menuOpen
    val selecting = enabled && interaction.selecting
    var selectedText by remember(composer, messageId, text, enabled) { mutableStateOf<String?>(null) }
    var menuSelectionText by remember(composer, messageId, text, enabled) { mutableStateOf<String?>(null) }
    val selectionReader = remember(composer, messageId, text, enabled) { mutableStateOf<(() -> String)?>(null) }
    // A dialog takes focus; freeze only its invocation's real selection, never the whole body.
    val actionText = if (selecting) {
        if (expanded) menuSelectionText.orEmpty() else selectedText.orEmpty()
    } else text
    fun currentActionText(): String = if (selecting) selectionReader.value?.invoke().orEmpty() else text
    // 长按菜单已移除：长按直接进入选字模式，由 SelectionContainer 弹原生选字菜单。
    val openMenu = {
        if (enabled) {
            selectedText = null
            interaction = interaction.beginSelection(enabled, text.isNotBlank())
        }
    }
    fun notice(message: String) = Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    fun finishSelection() {
        interaction = CustomMessageInteractionState()
        selectedText = null
        menuSelectionText = null
        selectionReader.value = null
    }
    fun beginSelection() {
        if (enabled && text.isNotBlank()) {
            selectedText = null
            interaction = interaction.beginSelection(enabled, text.isNotBlank())
        }
    }
    // Activity Compose 1.13 resolves an owner even when enabled=false. A service overlay
    // may provide neither owner: leave Back to its existing window callback in that case.
    val backPressedOwner = LocalOnBackPressedDispatcherOwner.current
    val navigationEventOwner = LocalNavigationEventDispatcherOwner.current
    if (hasMessageBackHandlerOwner(backPressedOwner != null, navigationEventOwner != null)) {
        BackHandler(enabled = selecting && !expanded) { finishSelection() }
    }
    fun continueMessage(selected: String = currentActionText()) {
        when {
            !enabled -> notice("消息处理中，暂不可用")
            continueHandler == null -> notice("当前无法继续对话")
            continueHandler.saving || continueHandler.review != null -> notice("请先完成当前操作")
            // A real inline selection always uses the reviewed quote path, even at a boundary.
            selecting -> {
                if (selected.isBlank()) notice("尚未选中文字")
                else continueHandler.continueInNewChat(messageId, selected)
            }
            onBranch != null -> continueHandler.branchInNewChat(messageId)
            selected.isBlank() -> notice("没有可引用的文字")
            else -> continueHandler.continueInNewChat(messageId, selected)
        }
    }
    fun speak(selected: String) {
        if (speech.state.value.messageId == messageId && speech.state.value.phase != CustomSpeechPhase.ERROR) speech.stop()
        else speech.speak(messageId, selected)
    }
    val selectionActions = CustomSelectionActions(
        bindSelectionReader = { selectionReader.value = it },
        enabled = buildSet {
            if (enabled) {
                add(CustomSelectionAction.COPY)
                add(CustomSelectionAction.SPEAK)
                if (composer != null) add(CustomSelectionAction.QUOTE)
            }
            add(CustomSelectionAction.DONE)
        },
        perform = { action, selected ->
            when {
                action == CustomSelectionAction.DONE -> finishSelection()
                !enabled -> notice("消息处理中，暂不可用")
                action == CustomSelectionAction.QUOTE && composer == null -> notice("当前没有可引用的输入框")
                selected.isBlank() -> notice("尚未选中文字")
                else -> when (action) {
                    CustomSelectionAction.COPY -> clipboard.setText(AnnotatedString(selected))
                    CustomSelectionAction.SPEAK -> speak(selected)
                    CustomSelectionAction.QUOTE -> {
                        composer?.let { it.setTextAndPlaceCursorAtEnd(quoteWithDraft(selected, it.text.toString())) }
                        finishSelection()
                    }
                    CustomSelectionAction.DONE -> Unit
                }
            }
        },
    )
    // 快捷图标与长按菜单同口径（复制/选取文字/朗读/删除/编辑/在新对话中打开）：
    // agent 行（onRegenerate != null）原生按钮已渲染 复制/朗读/编辑/重新生成/删除，
    // 这里只补齐原生行没有的「选取文字」「在新对话中打开」；用户行整套都在这里出。
    // 快捷图标顺序：用户行 = 复制/编辑/删除/朗读/在新对话中打开（整套在此渲染）；
    // agent 行原生行已按 复制/重新生成/删除/朗读 排好，这里只补最后一项「在新对话中打开」。
    val toolbar: @Composable () -> Unit = {
        if (onRegenerate == null) {
            TooltipBox(text = "复制") {
                AnswerActionButton(
                    ChatActionIcons.Copy, "复制",
                    { clipboard.setText(AnnotatedString(actionText)) },
                    enabled = enabled && actionText.isNotBlank(),
                )
            }
            TooltipBox(text = "编辑") {
                AnswerActionButton(
                    ChatActionIcons.Edit, "编辑",
                    { onEdit?.invoke() },
                    enabled = enabled && onEdit != null,
                )
            }
            TooltipBox(text = "删除") {
                AnswerActionButton(
                    ChatActionIcons.Trash, "删除",
                    { onDelete?.invoke() },
                    enabled = enabled && onDelete != null,
                )
            }
            // 朗读：与左侧原生行同一套图标，且不依赖 LocalSpeechPlayback 提供者
            TooltipBox(text = "朗读") {
                AnswerActionButton(
                    if (speech.state.value.messageId == messageId &&
                        speech.state.value.phase != CustomSpeechPhase.ERROR
                    ) ChatActionIcons.Stop else ChatActionIcons.Volume,
                    "朗读",
                    { speak(actionText) },
                    enabled = enabled && actionText.isNotBlank(),
                    tint = if (speech.state.value.messageId == messageId &&
                        speech.state.value.phase != CustomSpeechPhase.ERROR
                    ) MiuixTheme.colorScheme.primary else null,
                )
            }
        }
        TooltipBox(text = "在新对话中打开") {
            AnswerActionButton(ChatActionIcons.Branch, "在新对话中打开", { continueMessage() })
        }
    }
    Column {
        key(composer, messageId, text) {
            CompositionLocalProvider(
                LocalCustomSelectionActions provides selectionActions,
                LocalCustomMessageActionSlots provides toolbar,
                LocalCustomSpeechController provides speech,
            ) {
                androidx.compose.foundation.layout.Box(
                    modifier = androidx.compose.ui.Modifier,
                ) {
                    content(selecting, openMenu) { selected ->
                        if (selecting) selectedText = selected.takeIf(String::isNotBlank)
                    }
                }
            }
        }
        CustomSpeechControls(speech, messageId)
    }
}
