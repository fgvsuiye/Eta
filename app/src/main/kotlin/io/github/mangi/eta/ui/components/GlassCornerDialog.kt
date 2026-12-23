package io.github.mangi.eta.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.ui.components.chat.ChatInputPopupMargin
import kotlin.math.roundToInt
import top.yukonga.miuix.kmp.glass.GlassPopupAnchor
import top.yukonga.miuix.kmp.glass.GlassPopupDefaults
import top.yukonga.miuix.kmp.glass.GlassPopupSizing
import top.yukonga.miuix.kmp.glass.GlassTransformPopup
import top.yukonga.miuix.kmp.window.LocalWindowComponentFrame
import top.yukonga.miuix.kmp.window.WindowComponentFrame

/** 使用窗口像素，与任务清单共享输入区上沿和间距。宽屏时在当前聊天栏内居中。 */
internal fun Density.statusPopupBounds(
    inputArea: IntRect,
    safeArea: IntRect,
    windowHeight: Int,
): IntRect? {
    if (inputArea.isEmpty) return null
    val start = maxOf(inputArea.left, safeArea.left)
    val end = minOf(inputArea.right, safeArea.right)
    val bottom = minOf(inputArea.top, safeArea.bottom) - ChatInputPopupMargin.roundToPx()
    val width = minOf(end - start, 560.dp.roundToPx())
    val height = minOf(
        bottom - safeArea.top - GlassPopupDefaults.SafeMargin.roundToPx(),
        (windowHeight * 0.62f).roundToInt(),
        GlassPopupDefaults.MaxHeight.roundToPx(),
    )
    if (width <= 0 || height <= 0) return null
    val left = start + (end - start - width) / 2
    return IntRect(left, bottom - height, left + width, bottom)
}

/** 内存和技能面板保留各自的形变起点，展开后共用相同的位置。 */
@Composable
internal fun GlassCornerDialog(
    show: Boolean,
    anchor: GlassPopupAnchor,
    inputAreaBounds: () -> IntRect,
    onDismiss: () -> Unit,
    anchorContent: @Composable () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val overlayBackdrop = currentGlassOverlayBackdrop()
    TopLayer {
        val density = LocalDensity.current
        val direction = LocalLayoutDirection.current
        val window = LocalWindowInfo.current.containerSize
        val host = LocalWindowComponentFrame.current
        val system = WindowInsets.systemBars.union(WindowInsets.displayCutout).union(WindowInsets.ime)
        val safe = host?.insets?.let { system.union(it) } ?: system
        val bounds = with(density) {
            statusPopupBounds(
                inputArea = inputAreaBounds(),
                safeArea = IntRect(
                    left = safe.getLeft(this, direction),
                    top = safe.getTop(this),
                    right = window.width - safe.getRight(this, direction),
                    bottom = window.height - safe.getBottom(this),
                ),
                windowHeight = window.height,
            )
        }
        if (bounds == null) {
            if (show) LaunchedEffect(Unit) { onDismiss() }
            return@TopLayer
        }

        // Miuix 的水平对齐参考入口按钮。只约束当前弹窗的可放置范围，保留原始锚点与全窗点击遮罩。
        val frame = remember(host, window, bounds) {
            WindowComponentFrame(
                insets = WindowInsets(
                    left = bounds.left,
                    top = bounds.top,
                    right = window.width - bounds.right,
                    bottom = window.height - bounds.bottom,
                ),
                topCornerRadius = host?.topCornerRadius ?: 0.dp,
                bottomCornerRadius = host?.bottomCornerRadius ?: 0.dp,
            )
        }
        val width = with(density) { bounds.width.toDp() }
        val height = with(density) { bounds.height.toDp() }
        CompositionLocalProvider(LocalWindowComponentFrame provides frame) {
            GlassTransformPopup(
                show = show,
                onDismissRequest = onDismiss,
                anchor = anchor,
                backdrop = overlayBackdrop,
                horizontalAlignment = Alignment.CenterHorizontally,
                sizing = GlassPopupSizing(minWidth = width, maxWidth = width, maxHeight = height, safeMargin = 0.dp),
                contentPadding = PaddingValues(0.dp),
                anchorContent = anchorContent,
            ) {
                // 外部固定尺寸，内部列表独立滚动。内边距包含在面板高度内，避免分数密度下出现像素误差。
                Column(
                    modifier = Modifier.fillMaxWidth().height(height).padding(horizontal = 16.dp, vertical = 14.dp),
                    content = content,
                )
            }
        }
    }
}
