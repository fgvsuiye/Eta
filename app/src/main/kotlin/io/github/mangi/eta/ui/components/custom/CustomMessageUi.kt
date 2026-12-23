package io.github.mangi.eta.ui.components.custom

import androidx.compose.ui.layout.positionInWindow
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInRoot
import android.graphics.drawable.ColorDrawable
import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal data class MessageMenuAction(
    val title: String,
    val icon: ImageVector,
    val unavailable: String? = null,
    val invoke: () -> Unit,
)

/** Content slot only: the existing message host still owns the single menu and controllers. */
internal val LocalCustomMessageActionSlots = compositionLocalOf<(@Composable () -> Unit)?> { null }

private val MessageMenuShape = RoundedCornerShape(20.dp)

/** 行高估算（图标 16 + 上下 padding 6*2 + spacing），用于把菜单钳制在屏幕内。 */
private val MenuRowEstimatedHeight = 36.dp

/**
 * por（time-iu v342）同款小弹窗：宽度 = 最长菜单文字 + 56dp，高度 wrapContent（≤ 0.75 屏）。
 * 无 dim、无背景模糊；窗口背景透明（否则首帧在圆角外露出方形黑底）。
 * 位置跟随长按手指（anchorPoint，窗口坐标），按手指右下方展开并钳制在屏幕内；无锚点时回中。
 * 进入动画 = spring 缩放 + 淡入。
 */
@Composable
internal fun CustomMessageMenuDialog(
    actions: List<MessageMenuAction>,
    anchorPoint: androidx.compose.ui.geometry.Offset?,
    show: Boolean,
    onDismiss: () -> Unit,
    onUnavailable: (String) -> Unit,
) {
    if (!show) return
    val configuration = LocalConfiguration.current
    val density = LocalDensity.current
    val screenW = configuration.screenWidthDp.dp
    val screenH = configuration.screenHeightDp.dp
    val measurer = rememberTextMeasurer()
    val textStyle = TextStyle(
        fontSize = 16.sp, lineHeight = 20.sp, letterSpacing = 0.sp,
        fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal,
        platformStyle = PlatformTextStyle(includeFontPadding = false),
    )
    val textWidth = actions.maxOfOrNull { measurer.measure(it.title, textStyle).size.width } ?: 0
    val menuWidth = with(density) { textWidth.toDp() + 56.dp }
        .coerceAtMost((screenW - 32.dp).coerceAtLeast(1.dp))
    val menuEstimatedHeight = with(density) { MenuRowEstimatedHeight * actions.size + 12.dp }
    // Dialog 内容区原点（root 坐标系）：把手指 root 坐标换算成 Dialog 内偏移，
    // 状态栏/导航栏 inset 差在相减时自动抵消。
    var dialogOrigin by remember { mutableStateOf<IntArray?>(null) }
    // 手指右下 12dp 展开；越界时向左/上收，保持 8dp 屏边距。无锚点（异常路径）回中。
    // 手指 root 坐标先平移掉 Dialog 内容区原点（onGloballyPositioned 实测值），
    // 得到 Dialog 内坐标；Dialog 原点初值 Zero 时（首帧未测）退化为直接使用。
    // anchorPoint 是屏幕绝对坐标；dialogOrigin 也是屏幕绝对坐标（实测），相减得 Dialog 内坐标。
    val anchorInDialog = anchorPoint?.let { anchor ->
        val origin = dialogOrigin
        if (origin == null) null else androidx.compose.ui.geometry.Offset(
            anchor.x - origin[0],
            anchor.y - origin[1],
        )
    }
    val (offsetX, offsetY) = if (anchorInDialog != null) {
        val anchorX = with(density) { anchorInDialog.x.toDp() }
        val anchorY = with(density) { anchorInDialog.y.toDp() }
        val x = (anchorX - 12.dp)
            .coerceIn(8.dp, (screenW - menuWidth - 8.dp).coerceAtLeast(8.dp))
        val y = (anchorY + 12.dp)
            .coerceIn(8.dp, (screenH - menuEstimatedHeight - 8.dp).coerceAtLeast(8.dp))
        Pair(x, y)
    } else {
        Pair((screenW - menuWidth) / 2, (screenH - menuEstimatedHeight) / 2)
    }
    val transitionState = remember { MutableTransitionState(false) }.apply { targetState = true }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(dismissOnClickOutside = true, usePlatformDefaultWidth = false),
    ) {
        val view = LocalView.current
        DisposableEffect(view) {
            val window = (view.parent as? DialogWindowProvider)?.window
            window?.setWindowAnimations(0)
            // 无 dim、无背景模糊；窗口背景必须透明——默认黑色窗口背景会在
            // 首帧从圆角外露出一个方形黑块。
            window?.setDimAmount(0f)
            window?.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            window?.setBackgroundDrawable(ColorDrawable(Color.Transparent.toArgb()))
            onDispose { }
        }
        AnimatedVisibility(
            visibleState = transitionState,
            enter = fadeIn(tween(120)) + scaleIn(spring(0.78f, 420f), initialScale = 0.92f),
        ) {
            // 全屏可点击层：点击菜单外任意位置关闭。不依赖系统的 outside-touch
            // （usePlatformDefaultWidth=false + 自定义背景下该回调不可靠）。
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .onGloballyPositioned { node ->
                        val loc = IntArray(2)
                        view.getLocationOnScreen(loc)
                        val win = node.positionInWindow()
                        dialogOrigin = intArrayOf(
                            loc[0] + win.x.toInt(),
                            loc[1] + win.y.toInt(),
                        )
                    }
                    .clickable(
                        interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss,
                    ),
                contentAlignment = Alignment.TopStart,
            ) {
                Column(
                    modifier = Modifier
                        .offset(x = offsetX, y = offsetY)
                        .width(menuWidth)
                        .heightIn(max = screenH * 0.75f)
                        .shadow(8.dp, MessageMenuShape)
                        .clip(MessageMenuShape)
                        .background(MiuixTheme.colorScheme.surfaceContainer)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    actions.forEach { action ->
                        val tint = MiuixTheme.colorScheme.onSurface.copy(
                            alpha = if (action.unavailable == null) 1f else 0.45f,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth()
                                .semantics { action.unavailable?.let { stateDescription = "不可用：$it" } }
                                .clickable {
                                    val reason = action.unavailable
                                    if (reason != null) onUnavailable(reason)
                                    else { onDismiss(); action.invoke() }
                                }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(action.icon, null, Modifier.size(16.dp), tint)
                            Text(action.title, style = textStyle, color = tint)
                        }
                    }
                }
            }
        }
    }
}

/** dp 偏移（布局相位不参与测量，仅放置）：菜单跟随手指用。 */
