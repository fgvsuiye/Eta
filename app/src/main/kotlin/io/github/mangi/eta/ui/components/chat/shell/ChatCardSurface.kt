package io.github.mangi.eta.ui.components.chat.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.data.model.ChatBackgroundSettings
import io.github.mangi.eta.data.model.ChatBackgroundType
import io.github.mangi.eta.data.model.ChatMessageSurfaceStyle
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.glass.GlassPopupDefaults
import top.yukonga.miuix.kmp.glass.glassPanel
import top.yukonga.miuix.kmp.material.GlassShape
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported

/** null 保留系统默认玻璃。「无底板」是明确的透明色，不能回退到玻璃。 */
internal val LocalChatCardSurface = staticCompositionLocalOf<ChatCardSurface?> { null }

internal data class ChatCardSurface(
    val fill: Color,
    val border: Color,
    val hasCard: Boolean = true,
    val backdrop: Backdrop? = null,
) {
    val useGlass: Boolean get() = backdrop != null
}

internal fun ChatBackgroundSettings.needsWallpaperGlass(): Boolean =
    type != ChatBackgroundType.NONE && surfaceStyle == ChatMessageSurfaceStyle.TRANSLUCENT_CARD &&
        cardAlpha > 0f && cardAlpha < 1f

internal fun resolveChatCardSurface(
    settings: ChatBackgroundSettings,
    isDark: Boolean,
    backdrop: Backdrop? = null,
): ChatCardSurface? {
    val plain = settings.type == ChatBackgroundType.NONE
    if (plain && settings.surfaceStyle == ChatMessageSurfaceStyle.SOLID_CARD) return null
    val edge = if (isDark) Color.White else Color.Black
    return when (settings.surfaceStyle) {
        ChatMessageSurfaceStyle.TRANSPARENT -> ChatCardSurface(Color.Transparent, Color.Transparent, hasCard = false)
        ChatMessageSurfaceStyle.SOLID_CARD -> ChatCardSurface(
            fill = if (isDark) Color(0xFF1C1D21) else Color.White,
            border = edge.copy(alpha = if (isDark) 0.07f else 0.055f),
        )
        ChatMessageSurfaceStyle.TRANSLUCENT_CARD -> {
            // 纯色背景和无采样路径只画一层柔和底色。玻璃路径只取这里的透明度。
            val base = when {
                isDark -> Color(0xFF454850)
                plain -> Color(0xFFEEF1F6)
                else -> Color.White
            }
            val fill = base.copy(alpha = settings.cardAlpha.coerceIn(0f, 1f))
            ChatCardSurface(
                fill = fill,
                border = if (fill.alpha < 0.02f) Color.Transparent
                    else edge.copy(alpha = if (isDark) 0.12f else 0.075f),
                backdrop = backdrop?.takeIf { settings.needsWallpaperGlass() && fill.alpha > 0f && fill.alpha < 1f },
            )
        }
    }
}

/** 复用弹窗色层材质但不带悬浮阴影/描边；聊天卡片只采样独立壁纸，避免采到自身。 */
@Composable
internal fun Modifier.chatCardSurface(
    surface: ChatCardSurface,
    shape: Shape,
    borderColor: Color = surface.border,
    borderWidth: Dp = 0.5.dp,
): Modifier {
    if (!surface.useGlass || !isRuntimeShaderSupported()) {
        return clip(shape).background(surface.fill)
            .then(if (borderColor.alpha > 0f) Modifier.border(borderWidth, borderColor, shape) else Modifier)
    }
    val glassShape = remember(shape) {
        when (shape) {
            is GlassShape -> shape
            is CornerBasedShape -> GlassShape(shape.topStart, shape.topEnd, shape.bottomEnd, shape.bottomStart)
            else -> GlassShape(18.dp)
        }
    }
    val popup = GlassPopupDefaults.visuals()
    // 消息不是悬浮弹窗：去掉弹窗阴影和材质描边，避免被栏区再次模糊成厚暗圈。
    // alpha 只控制玻璃色层；不再额外覆盖 fill，以免壁纸再次压暗。
    val panel = glassPanel(
        backdrop = surface.backdrop,
        shape = glassShape,
        style = popup.style,
        alpha = surface.fill.alpha,
        material = popup.material,
        stroke = null,
        shadow = null,
        shading = false,
    )
    // 保留编辑消息和按住说话时的强调边框。
    return if (borderColor != surface.border && borderColor.alpha > 0f) {
        panel.border(borderWidth, borderColor, glassShape)
    } else panel
}
