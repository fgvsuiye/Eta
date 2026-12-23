package io.github.mangi.eta.ui.components.chat

import androidx.compose.foundation.border
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.ui.components.chat.shell.LocalChatCardSurface
import io.github.mangi.eta.ui.components.chat.shell.chatCardSurface
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.glass.glassPanel
import top.yukonga.miuix.kmp.material.GlassDefaults
import top.yukonga.miuix.kmp.material.GlassEdgeStrokes
import top.yukonga.miuix.kmp.material.GlassMaterials
import top.yukonga.miuix.kmp.material.GlassShadows
import top.yukonga.miuix.kmp.material.GlassShape
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.squircle.squircleBorder
import top.yukonga.miuix.kmp.squircle.squircleSurface
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 输入框和接替输入框的问答使用同一块底板。无底板是明确设置，不能回退到玻璃。 */
@Composable
internal fun Modifier.chatComposerPanel(
    backdrop: Backdrop?,
    borderColor: Color = LocalChatCardSurface.current?.border ?: MiuixTheme.colorScheme.outline.copy(alpha = 0.5f),
    borderWidth: Dp = 0.5.dp,
    emphasizeBorder: Boolean = false,
): Modifier {
    val radius = 24.dp
    val shape = remember { GlassShape(radius) }
    val surface = LocalChatCardSurface.current
    if (surface != null) {
        return chatCardSurface(surface, shape, borderColor, borderWidth)
    }

    // 原版输入框只读消息列表，不能采样包含输入栏的 scene/page。
    val colors = MiuixTheme.colorScheme
    val dark = colors.surface.luminance() < 0.5f
    val fill = if (!dark && colors.surfaceContainer == colors.surface) Color(0xFFF5F6F8) else colors.surfaceContainer
    val panel = glassPanel(
        backdrop = backdrop,
        shape = shape,
        style = GlassDefaults.style(dark),
        material = GlassMaterials.puredThinGlass(dark),
        stroke = GlassEdgeStrokes.forTheme(
            isDark = dark,
            light = GlassEdgeStrokes.SmallLight,
            dark = GlassEdgeStrokes.SmallDark,
        ),
        shadow = GlassShadows.Regular,
        shading = false,
        fallback = Modifier
            .squircleSurface(color = fill, cornerRadius = radius)
            .squircleBorder(width = borderWidth, color = borderColor, cornerRadius = radius),
    )
    val hasGlass = backdrop != null && isRuntimeShaderSupported()
    return if (emphasizeBorder && hasGlass) panel.border(borderWidth, borderColor, shape) else panel
}
