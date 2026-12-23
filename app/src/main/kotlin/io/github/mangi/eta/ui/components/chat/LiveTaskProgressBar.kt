package io.github.mangi.eta.ui.components.chat

import android.animation.ValueAnimator
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.animation.core.snap
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.tasklist.TaskListItemSnapshot
import io.github.mangi.eta.agent.tasklist.TaskListItemStatus
import io.github.mangi.eta.agent.tasklist.TaskListSnapshot
import io.github.mangi.eta.ui.components.StatusError
import io.github.mangi.eta.ui.components.chat.shell.LocalChatCardSurface
import io.github.mangi.eta.ui.components.chat.shell.chatCardSurface
import io.github.mangi.eta.ui.components.StatusSuccess
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 底部固定的实时任务进度条。
 *
 * 交互模型刻意保持克制：默认折叠成紧凑摘要，点一下向上展开完整清单，再点收起。
 * 标题中的分子和任务名取自同一项，分段条表达各项状态。
 *
 * 展开方向：本组件通常贴在聊天列表底部，卡片底边固定，因此新增内容会**向上**生长；
 * 这里仍按「摘要在上、清单在下」的组织方式来写，视觉上就是向上平滑展开。
 */
@Composable
internal fun LiveTaskProgressBar(
    snapshot: TaskListSnapshot,
    modifier: Modifier = Modifier,
) {
    val colors = MiuixTheme.colorScheme
    val isDark = colors.surface.luminance() < 0.5f
    var expanded by remember { mutableStateOf(false) }

    val summary = remember(snapshot.items) { taskStepSummary(snapshot) } ?: return
    val arrowRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "live_task_arrow",
    )

    val shellShape = RoundedCornerShape(18.dp)
    val surface = LocalChatCardSurface.current
    Column(
        modifier = if (surface != null) {
            modifier.chatCardSurface(surface, shellShape)
        } else {
            modifier.clip(shellShape)
                .shadow(elevation = 4.dp, shape = shellShape, clip = false)
                .background(colors.surfaceContainerHigh, shellShape)
                .border(0.5.dp, colors.outline.copy(alpha = 0.3f), shellShape)
        },
    ) {
        Column(
            modifier = Modifier.fillMaxWidth()
                .clickable { expanded = !expanded }
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                TaskStepIndicator(summary, isDark)
                Crossfade(
                    targetState = summary.title,
                    animationSpec = tween(180),
                    modifier = Modifier.weight(1f),
                    label = "task_title",
                ) { title ->
                    Text(
                        text = title,
                        style = MiuixTheme.textStyles.body2.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium),
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowUp,
                    contentDescription = stringResource(
                        if (expanded) R.string.task_list_collapse else R.string.task_list_expand,
                    ),
                    modifier = Modifier.size(18.dp).graphicsLayer { rotationZ = arrowRotation },
                    tint = colors.onSurfaceVariantSummary,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                snapshot.items.forEachIndexed { index, item ->
                    key(index, item.id) {
                        TaskSegment(item.status, isDark, Modifier.weight(1f))
                    }
                }
            }
        }
        AnimatedVisibility(
            visible = expanded,
            enter = ExpandDownEnter,
            exit = CollapseUpExit,
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(0.5.dp)
                        .background(MiuixTheme.colorScheme.outline.copy(alpha = 0.3f)),
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 220.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    snapshot.items.forEachIndexed { index, item ->
                        key(index, item.id) {
                            TaskListItemRow(item = item, isDark = isDark, number = index + 1)
                        }
                    }
                }
            }
        }
    }
}

internal data class TaskStepSummary(
    val number: Int,
    val title: String,
    val status: TaskListItemStatus,
    val total: Int,
    val previousDone: Int?,
    val failed: Int?,
    val allDone: Boolean,
) {
    val positionLabel: String get() = "$number/$total"
}

internal fun taskStepSummary(snapshot: TaskListSnapshot): TaskStepSummary? {
    val items = snapshot.items
    if (items.isEmpty()) return null
    val running = items.indexOfFirst { it.status == TaskListItemStatus.IN_PROGRESS }
    val failed = items.indexOfFirst { it.status == TaskListItemStatus.FAILED }
    val done = items.indexOfLast { it.status == TaskListItemStatus.COMPLETED }
    val index = listOf(running, failed, done, 0).first { it >= 0 }
    val item = items[index]
    return TaskStepSummary(
        number = index + 1, title = item.title, status = item.status, total = items.size,
        previousDone = (done + 1).takeIf { done >= 0 && done != index },
        failed = (failed + 1).takeIf { failed >= 0 && failed != index },
        allDone = snapshot.allCompleted,
    )
}

@Composable
private fun stepStatus(status: TaskListItemStatus) = stringResource(when (status) {
    TaskListItemStatus.COMPLETED -> R.string.live_step_done
    TaskListItemStatus.IN_PROGRESS -> R.string.live_step_running
    TaskListItemStatus.PENDING -> R.string.live_step_pending
    TaskListItemStatus.FAILED -> R.string.live_step_failed
})

private fun runningBlue(isDark: Boolean) = if (isDark) Color(0xFF69B4FF) else Color(0xFF287FF3)

@Composable
private fun taskStatusInk(status: TaskListItemStatus, isDark: Boolean): Color = when (status) {
    TaskListItemStatus.IN_PROGRESS -> if (isDark) Color(0xFF91C6FF) else Color(0xFF165DBA)
    TaskListItemStatus.COMPLETED -> if (isDark) Color(0xFF82DDA2) else Color(0xFF187442)
    TaskListItemStatus.FAILED -> StatusError
    TaskListItemStatus.PENDING -> MiuixTheme.colorScheme.onSurfaceVariantSummary
}

/** 实时和归档清单共用。数字独立测量，让长标题先省略。 */
@Composable
internal fun TaskStepIndicator(step: TaskStepSummary, isDark: Boolean) {
    val ink = taskStatusInk(step.status, isDark)
    val description = stringResource(R.string.live_step_label, step.number, stepStatus(step.status)) +
        ", " + stringResource(R.string.live_step_total, step.total)
    Row(
        modifier = Modifier.clearAndSetSemantics { stateDescription = description },
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Rounded.Checklist,
            contentDescription = null,
            modifier = Modifier.size(19.dp),
            tint = ink,
        )
        Text(
            text = step.positionLabel,
            color = ink,
            style = MiuixTheme.textStyles.body2.copy(
                fontSize = 12.5.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold,
                fontFeatureSettings = "tnum", letterSpacing = 0.35.sp,
            ),
            maxLines = 1,
            modifier = Modifier.background(ink.copy(alpha = if (isDark) 0.14f else 0.09f), CircleShape)
                .padding(horizontal = 8.dp, vertical = 2.dp),
        )
    }
}

@Composable
private fun TaskSegment(status: TaskListItemStatus, isDark: Boolean, modifier: Modifier) {
    val active = status == TaskListItemStatus.IN_PROGRESS
    val motionEnabled = rememberTaskSegmentMotionEnabled(active)
    val phase = rememberTaskSegmentSweep(motionEnabled)
    val target = when (status) {
        TaskListItemStatus.COMPLETED -> StatusSuccess
        TaskListItemStatus.FAILED -> StatusError
        TaskListItemStatus.IN_PROGRESS -> runningBlue(isDark)
        TaskListItemStatus.PENDING -> MiuixTheme.colorScheme.onSurface.copy(alpha = if (isDark) 0.18f else 0.12f)
    }
    val color by animateColorAsState(
        target, if (motionEnabled) tween(320) else snap(), label = "task_segment_color",
    )
    // 条高恢复原来的 5dp；加厚的是条内光点和尾迹，而不是进度条本身。
    // 提高与蓝底的明度差；只调颜色与透明度，不改变光体粗细或收尖轮廓。
    val glow = lerp(target, Color(0xFFF0FAFF), if (isDark) 0.86f else 0.82f)
    Canvas(modifier.height(TaskSegmentHeightDp.dp).clip(CircleShape)) {
        drawRect(color)
        // 仅运行且系统允许动画时才有无限动画；相位只在绘制期读取。
        phase?.let { sweep ->
            val geometry = taskSegmentSweepGeometry(size.width, size.height, sweep.value)
                ?: return@let
            val strength = geometry.strength
            if (strength <= 0f) return@let
            val center = Offset(geometry.headX, size.height / 2f)
            // 恢复流星式光点+收尖拖尾。尾部靠近光点时覆盖约九成条高，
            // 不再使用细白线，也不画成上一版铺满一段的矩形扫光。
            val halfTail = geometry.tailHalfHeight
            val trailPath = androidx.compose.ui.graphics.Path().apply {
                moveTo(geometry.tailStartX, center.y)
                quadraticTo(
                    geometry.tailStartX + geometry.tailLength * 0.42f,
                    center.y - halfTail * 0.80f,
                    geometry.headX, center.y - halfTail,
                )
                lineTo(geometry.headX, center.y + halfTail)
                quadraticTo(
                    geometry.tailStartX + geometry.tailLength * 0.42f,
                    center.y + halfTail * 0.80f,
                    geometry.tailStartX, center.y,
                )
                close()
            }
            drawPath(
                path = trailPath,
                brush = Brush.horizontalGradient(
                    0f to glow.copy(alpha = 0f),
                    0.20f to glow.copy(alpha = 0.10f * strength),
                    0.55f to glow.copy(alpha = 0.40f * strength),
                    0.85f to glow.copy(alpha = 0.70f * strength),
                    1f to glow.copy(alpha = 0.82f * strength),
                    startX = geometry.tailStartX,
                    endX = geometry.headX,
                ),
            )
            drawCircle(
                brush = Brush.radialGradient(
                    0f to glow.copy(alpha = 0.46f * strength),
                    0.45f to glow.copy(alpha = 0.22f * strength),
                    1f to glow.copy(alpha = 0f),
                    center = center,
                    radius = geometry.haloRadius,
                ),
                radius = geometry.haloRadius,
                center = center,
            )
            // 光点直径仍为条高的 84%，以近白中心提高辨识度，边缘保留蓝青过渡。
            // 不叠加小白核；halo 由原有圆角裁剪在进度条内部。
            drawCircle(
                brush = Brush.radialGradient(
                    0f to Color(0xFFF5FCFF).copy(alpha = 0.96f * strength),
                    0.42f to glow.copy(alpha = 0.90f * strength),
                    0.78f to glow.copy(alpha = 0.58f * strength),
                    1f to glow.copy(alpha = 0f),
                    center = center,
                    radius = geometry.coreRadius,
                ),
                radius = geometry.coreRadius,
                center = center,
            )
        }
    }
}

internal const val TaskSegmentHeightDp = 5
internal const val TaskSegmentMeteorDurationMillis = 1_900

/** 纯像素几何：不依赖 Compose，覆盖窄分段、密度缩放与完整离屏边界。 */
internal data class TaskSegmentSweepGeometry(
    val headX: Float,
    val tailLength: Float,
    val haloRadius: Float,
    val coreRadius: Float,
    val tailHalfHeight: Float,
    val strength: Float,
) {
    val tailStartX: Float get() = headX - tailLength
}

internal fun taskSegmentSweepGeometry(
    width: Float,
    height: Float,
    phase: Float,
): TaskSegmentSweepGeometry? {
    if (!width.isFinite() || !height.isFinite() || width <= 0f || height <= 0f ||
        !phase.isFinite() || phase !in 0f..1f
    ) return null
    // 沿用原流星尾长比例，仅扩大纵向光体，保证仍是“点带尾”而非扫光带。
    val tailLength = maxOf(width * 0.58f, height * 5f).coerceAtMost(width * 0.88f)
    val haloRadius = height * 1.10f
    val travelDistance = width + tailLength + haloRadius * 2f
    if (!travelDistance.isFinite()) return null
    return TaskSegmentSweepGeometry(
        headX = -haloRadius + phase * travelDistance,
        tailLength = tailLength,
        haloRadius = haloRadius,
        coreRadius = height * 0.42f,
        tailHalfHeight = height * 0.44f,
        strength = taskSegmentSweepEnvelope(phase),
    )
}

/** 循环首尾的亮度和一阶变化均为零，非法相位不产生亮斑。 */
internal fun taskSegmentSweepEnvelope(phase: Float): Float {
    if (!phase.isFinite()) return 0f
    val edge = (minOf(phase, 1f - phase) / 0.16f).coerceIn(0f, 1f)
    return edge * edge * (3f - 2f * edge)
}

/** 仅运行态注册监听；系统禁动画时移除无限动画，恢复后即时重建。 */
@Composable
private fun rememberTaskSegmentMotionEnabled(active: Boolean): Boolean {
    if (!active) return false
    val resolver = LocalContext.current.contentResolver
    var enabled by remember(resolver) { mutableStateOf(ValueAnimator.areAnimatorsEnabled()) }
    DisposableEffect(resolver) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                enabled = ValueAnimator.areAnimatorsEnabled()
            }
        }
        resolver.registerContentObserver(
            Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false, observer,
        )
        enabled = ValueAnimator.areAnimatorsEnabled()
        onDispose { resolver.unregisterContentObserver(observer) }
    }
    return enabled
}

@Composable
private fun rememberTaskSegmentSweep(active: Boolean): State<Float>? {
    if (!active) return null
    return rememberInfiniteTransition(label = "task_segment_soft_glow").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(TaskSegmentMeteorDurationMillis, easing = LinearEasing)),
        label = "task_segment_soft_glow_phase",
    )
}

/**
 * 单个任务步骤行：进度条展开区与「工作过程」归档卡片共用，保证两处视觉完全一致。
 *
 * 四种状态各用一套自绘标记，而不是复用 Material 图标——
 * 圆环 / 双环的线宽与直径需要精确控制，图标字体在 14dp 下会糊。
 */
@Composable
internal fun TaskListItemRow(
    item: TaskListItemSnapshot,
    isDark: Boolean,
    number: Int,
    modifier: Modifier = Modifier,
) {
    val colors = MiuixTheme.colorScheme
    val ink = taskStatusInk(item.status, isDark)
    val label = stepStatus(item.status)
    val description = stringResource(R.string.live_step_label, number, label)
    val active = item.status == TaskListItemStatus.IN_PROGRESS
    val secondaryInk = colors.onSurfaceVariantSummary
    val highlight = if (active) runningBlue(isDark).copy(alpha = if (isDark) 0.11f else 0.07f)
        else Color.Transparent
    Column(
        modifier = modifier.fillMaxWidth()
            .semantics(mergeDescendants = true) { stateDescription = description }
            .background(highlight, RoundedCornerShape(11.dp))
            .padding(horizontal = 8.dp, vertical = 6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            TaskStatusMark(
                status = item.status,
                accent = runningBlue(isDark),
                errorColor = StatusError,
                pendingRing = colors.onSurface.copy(alpha = if (isDark) 0.32f else 0.26f),
            )
            Text(
                text = item.title,
                modifier = Modifier.weight(1f),
                style = MiuixTheme.textStyles.footnote2.copy(
                    fontSize = 13.sp, lineHeight = 18.sp,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                ),
                color = when (item.status) {
                    TaskListItemStatus.PENDING -> secondaryInk
                    TaskListItemStatus.FAILED -> ink
                    else -> colors.onSurface
                },
            )
            Text(
                text = label,
                style = MiuixTheme.textStyles.footnote2.copy(
                    fontSize = 11.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                ),
                color = ink,
                maxLines = 1,
                modifier = Modifier.clearAndSetSemantics { }
                    .widthIn(min = 54.dp)
                    .background(ink.copy(alpha = if (isDark) 0.14f else 0.09f), CircleShape)
                    .padding(horizontal = 8.dp, vertical = 2.dp),
            )
        }
        // 详情在标签下方使用整行宽度，起点和标题对齐。
        if (!item.detail.isNullOrBlank()) {
            Text(
                text = item.detail,
                modifier = Modifier.padding(start = 23.dp, top = 2.dp),
                style = MiuixTheme.textStyles.footnote2.copy(fontSize = 11.5.sp, lineHeight = 16.sp),
                color = secondaryInk,
            )
        }
    }
}

@Composable
private fun TaskStatusMark(
    status: TaskListItemStatus,
    accent: Color,
    errorColor: Color,
    pendingRing: Color,
) {
    when (status) {
        TaskListItemStatus.COMPLETED -> Canvas(modifier = Modifier.size(14.dp)) {
            drawCircle(color = StatusSuccess, radius = size.minDimension / 2f)
            val w = size.width
            val h = size.height
            val stroke = size.minDimension * 0.16f
            drawLine(
                color = Color.White,
                start = Offset(w * 0.26f, h * 0.52f),
                end = Offset(w * 0.44f, h * 0.70f),
                strokeWidth = stroke,
                cap = StrokeCap.Round,
            )
            drawLine(
                color = Color.White,
                start = Offset(w * 0.44f, h * 0.70f),
                end = Offset(w * 0.75f, h * 0.32f),
                strokeWidth = stroke,
                cap = StrokeCap.Round,
            )
        }

        TaskListItemStatus.IN_PROGRESS -> Canvas(modifier = Modifier.size(14.dp)) {
            val radius = size.minDimension / 2f
            val center = Offset(size.width / 2f, size.height / 2f)
            // 外环：半透明，给「正在转动」留出呼吸感
            drawCircle(
                color = accent.copy(alpha = 0.24f),
                radius = radius,
                center = center,
            )
            drawCircle(
                color = accent.copy(alpha = 0.55f),
                radius = radius * 0.58f,
                center = center,
            )
            drawCircle(
                color = accent,
                radius = radius * 0.30f,
                center = center,
            )
        }

        TaskListItemStatus.PENDING -> Canvas(modifier = Modifier.size(14.dp)) {
            val inset = 1.5f
            drawCircle(
                color = pendingRing,
                radius = size.minDimension / 2f - inset,
                center = Offset(size.width / 2f, size.height / 2f),
                style = Stroke(width = 1.5.dp.toPx()),
            )
        }

        TaskListItemStatus.FAILED -> Canvas(modifier = Modifier.size(14.dp)) {
            drawCircle(color = errorColor, radius = size.minDimension / 2f)
            val w = size.width
            val h = size.height
            val stroke = size.minDimension * 0.16f
            drawLine(
                color = Color.White,
                start = Offset(w * 0.5f, h * 0.24f),
                end = Offset(w * 0.5f, h * 0.56f),
                strokeWidth = stroke,
                cap = StrokeCap.Round,
            )
            drawCircle(
                color = Color.White,
                radius = size.minDimension * 0.085f,
                center = Offset(w * 0.5f, h * 0.74f),
            )
        }
    }
}
