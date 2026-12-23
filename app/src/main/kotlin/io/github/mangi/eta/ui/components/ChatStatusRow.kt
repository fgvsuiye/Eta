package io.github.mangi.eta.ui.components

import android.app.ActivityManager
import android.content.Context
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.eta.R
import io.github.mangi.eta.ui.components.chat.ChatActionIcons
import io.github.mangi.eta.ui.model.AgentContextUsageUi
import io.github.mangi.eta.ui.model.ToolAccessUiState
import io.github.mangi.eta.ui.model.ToolToggleItem
import io.github.mangi.eta.ui.model.ToolToggleKind
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassPopupAnchor
import top.yukonga.miuix.kmp.glass.glassPopupAnchor
import top.yukonga.miuix.kmp.glass.glassPopupAnchorContent
import top.yukonga.miuix.kmp.glass.rememberGlassPopupAnchor
import top.yukonga.miuix.kmp.theme.MiuixTheme

// 输入栏状态行（por 口径终版）：
// 左侧只读数值「用量/窗口」；右侧「MCP/技能」与「内存」两个入口。
// 弹窗为 GlassTransformPopup：从入口锚点形变展开，关闭时图标缩回入口。

internal val LocalToolAccess = compositionLocalOf<ToolAccessHost?> { null }

internal class ToolAccessHost(
    private val mcpItems: () -> List<ToolToggleItem>,
    private val skillItems: () -> List<ToolToggleItem>,
    private val onToggle: (ToolToggleItem, Boolean) -> Unit,
) {
    fun items(): List<ToolToggleItem> = mcpItems() + skillItems()
    fun mcp(): List<ToolToggleItem> = mcpItems()
    fun skills(): List<ToolToggleItem> = skillItems()
    fun state(): ToolAccessUiState = ToolAccessUiState(items = items())
    fun toggle(item: ToolToggleItem, enabled: Boolean) = onToggle(item, enabled)
}

@Composable
internal fun ChatStatusRow(
    contextUsage: AgentContextUsageUi,
    inputAreaBounds: () -> IntRect,
    modifier: Modifier = Modifier,
) {
    val host = LocalToolAccess.current ?: return
    val context = LocalContext.current
    var showToolsSheet by remember { mutableStateOf(false) }
    var showMemorySheet by remember { mutableStateOf(false) }
    val toolsAnchor = rememberGlassPopupAnchor()
    val memoryAnchor = rememberGlassPopupAnchor()

    // por 口径：物理内存百分比（ActivityManager），2 秒一拍。
    var memoryUsage by remember { mutableStateOf(readMemoryUsage(context)) }
    LaunchedEffect(context) {
        while (true) {
            memoryUsage = readMemoryUsage(context)
            delay(MEMORY_REFRESH_MILLIS)
        }
    }

    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            StatusChipText(
                text = formatTokens(contextUsage.contextTokens) + "/" +
                    (contextUsage.contextWindow?.takeIf { it > 0 }?.let { formatTokens(it) } ?: "—"),
            )
        }
        StatusEntryChip(
            icon = ChatActionIcons.Database,
            text = stringResource(R.string.tool_access_mcp_skill_chip),
            onClick = { showToolsSheet = true },
            expanded = showToolsSheet,
            anchor = toolsAnchor,
        )
        StatusEntryChip(
            icon = ChatActionIcons.Gauge,
            text = stringResource(R.string.memory_capsule, memoryUsage.usedPercent),
            onClick = { showMemorySheet = true },
            expanded = showMemorySheet,
            anchor = memoryAnchor,
        )
    }
    GlassCornerDialog(
        inputAreaBounds = inputAreaBounds,
        show = showToolsSheet,
        anchor = toolsAnchor,
        onDismiss = { showToolsSheet = false },
        anchorContent = {
            StatusEntryChipContent(
                icon = ChatActionIcons.Database,
                text = stringResource(R.string.tool_access_mcp_skill_chip),
            )
        },
    ) {
        val state = host.state()
        StatsSectionHeader(
            title = stringResource(R.string.tool_access_title),
            icon = ChatActionIcons.Database,
            value = stringResource(
                R.string.tool_access_summary,
                state.mcpEnabled, state.mcpItems.size,
                state.skillEnabled, state.skillItems.size,
            ),
        )
        StatsDivider()
        Box(Modifier.fillMaxWidth().weight(1f)) {
            ToolToggleList(state = state, onToggle = host::toggle)
        }
    }
    GlassCornerDialog(
        inputAreaBounds = inputAreaBounds,
        show = showMemorySheet,
        anchor = memoryAnchor,
        onDismiss = { showMemorySheet = false },
        anchorContent = {
            StatusEntryChipContent(
                icon = ChatActionIcons.Gauge,
                text = stringResource(R.string.memory_capsule, memoryUsage.usedPercent),
            )
        },
    ) {
        MemoryUsageSheet(onDismiss = { showMemorySheet = false })
    }
}

@Composable
internal fun StatsSectionHeader(title: String, value: String?, icon: ImageVector? = null) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) {
            top.yukonga.miuix.kmp.basic.Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(14.dp),
                tint = MiuixTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text = title,
            style = MiuixTheme.textStyles.body1.copy(
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
            ),
            color = MiuixTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.width(8.dp))
        if (value != null) {
            Spacer(Modifier.weight(1f))
            Text(
                text = value,
                style = MiuixTheme.textStyles.footnote2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
    }
}

@Composable
internal fun StatsDivider() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
    )
}

@Composable
internal fun StatsDetailRow(label: String, value: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = label,
            style = MiuixTheme.textStyles.footnote1.copy(fontSize = 12.sp, lineHeight = 18.sp),
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
        Spacer(Modifier.weight(1f))
        Text(
            text = value,
            style = MiuixTheme.textStyles.footnote1.copy(fontSize = 12.sp, lineHeight = 18.sp),
            color = MiuixTheme.colorScheme.onSurface,
        )
    }
}

/** MCP 与技能共用一个合并面板：两组同窗显示，各自独立开关。 */
@Composable
private fun ToolToggleList(
    state: ToolAccessUiState,
    onToggle: (ToolToggleItem, Boolean) -> Unit,
) {
    // 在固定高度的弹窗内容里占满剩余空间，内容超出时内部滚动。
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
    ) {
        if (state.mcpItems.isNotEmpty()) {
            StatsGroupLabel(text = stringResource(R.string.tool_access_mcp_section))
            state.mcpItems.forEach { ToolToggleRow(item = it, onToggle = onToggle) }
        }
        if (state.skillItems.isNotEmpty()) {
            StatsGroupLabel(text = stringResource(R.string.tool_access_skill_section))
            state.skillItems.forEach { ToolToggleRow(item = it, onToggle = onToggle) }
        }
        if (state.items.isEmpty()) {
            Text(
                text = stringResource(R.string.tool_access_empty),
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(vertical = 16.dp),
            )
        }
        Text(
            text = stringResource(R.string.tool_access_effect_note),
            style = MiuixTheme.textStyles.footnote2,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            modifier = Modifier.padding(top = 8.dp),
        )
    }
}

@Composable
private fun StatsGroupLabel(text: String) {
    Text(
        text = text,
        style = MiuixTheme.textStyles.footnote2,
        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        modifier = Modifier.padding(top = 6.dp, bottom = 2.dp),
    )
}

@Composable
private fun StatusChipText(
    text: String,
    modifier: Modifier = Modifier,
    ellipsis: Boolean = true,
) {
    val shape = RoundedCornerShape(8.dp)
    Text(
        text = text,
        style = MiuixTheme.textStyles.footnote2,
        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        maxLines = 1,
        overflow = if (ellipsis) TextOverflow.Ellipsis else TextOverflow.Clip,
        softWrap = false,
        modifier = modifier
            .clip(shape)
            .then(if (!ellipsis) Modifier.horizontalScroll(rememberScrollState()) else Modifier)
            .padding(horizontal = 2.dp, vertical = 2.dp),
    )
}

/** 带图标的状态行入口：按下缩小、展开时保持轻压，弹窗从它形变展开。 */
@Composable
private fun StatusEntryChip(
    icon: ImageVector,
    text: String,
    onClick: () -> Unit,
    expanded: Boolean,
    anchor: GlassPopupAnchor,
) {
    val shape = RoundedCornerShape(8.dp)
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val scale = animateFloatAsState(
        targetValue = when { pressed -> 0.88f; expanded -> 0.94f; else -> 1f },
        animationSpec = spring(dampingRatio = 0.76f, stiffness = 520f),
        label = "statusChipScale",
    )
    val tint = MiuixTheme.colorScheme.onSurfaceVariantSummary
    val activeBg = if (expanded) MiuixTheme.colorScheme.onSurface.copy(alpha = 0.06f) else Color.Transparent
    Row(
        modifier = Modifier
            .glassPopupAnchor(anchor = anchor, cornerRadius = 8.dp)
            .clip(shape)
            .background(activeBg, shape)
            .clickable(interactionSource = interactions, indication = null, onClick = onClick)
            .graphicsLayer { scaleX = scale.value; scaleY = scale.value }
            .glassPopupAnchorContent(anchor)
            .padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        top.yukonga.miuix.kmp.basic.Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(14.dp),
            tint = tint,
        )
        Text(
            text = text,
            style = MiuixTheme.textStyles.footnote2,
            color = tint,
            maxLines = 1,
            overflow = TextOverflow.Clip,
            softWrap = false,
        )
    }
}

/** 关闭动画中的“幽灵内容”：不带背景的图标与文字，从弹窗位置缩回入口。 */
@Composable
private fun StatusEntryChipContent(icon: ImageVector, text: String) {
    val tint = MiuixTheme.colorScheme.onSurfaceVariantSummary
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        top.yukonga.miuix.kmp.basic.Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(14.dp),
            tint = tint,
        )
        Text(
            text = text,
            style = MiuixTheme.textStyles.footnote2,
            color = tint,
            maxLines = 1,
        )
    }
}

// ---------- por 版内存口径（ActivityManager.MemoryInfo，只读，无需 Root） ----------

internal data class MemoryUsage(
    val usedPercent: Int,
    val usedBytes: Long,
    val availableBytes: Long,
    val totalBytes: Long,
    /** 内存拓展（ZRAM/Swap）。系统设置页把它算进"总计"，我们只作参考展示。 */
    val swapTotalBytes: Long = 0L,
    val swapUsedBytes: Long = 0L,
)

private const val MEMORY_REFRESH_MILLIS = 2_000L

internal fun readMemoryUsage(context: Context): MemoryUsage {
    val info = ActivityManager.MemoryInfo()
    val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
    am?.getMemoryInfo(info)
    val total = if (info.totalMem > 0) info.totalMem else 1L
    val used = (total - info.availMem).coerceAtLeast(0L)
    return MemoryUsage(
        usedPercent = ((used * 100.0) / total).let { if (it >= 99.5) 100 else it.toInt() },
        usedBytes = used,
        availableBytes = info.availMem,
        totalBytes = total,
    )
}

private fun formatTokens(tokens: Int?): String = when {
    tokens == null -> "—"
    tokens >= 1_000_000 -> String.format(java.util.Locale.US, "%.0fM", tokens / 1_000_000.0)
    tokens >= 1000 -> String.format(java.util.Locale.US, "%dK", tokens / 1000)
    else -> tokens.toString()
}

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1_000_000_000L -> String.format(java.util.Locale.US, "%.1fGB", bytes / 1_000_000_000.0)
    bytes >= 1_000_000L -> String.format(java.util.Locale.US, "%.0fMB", bytes / 1_000_000.0)
    else -> String.format(java.util.Locale.US, "%dKB", bytes / 1024)
}
