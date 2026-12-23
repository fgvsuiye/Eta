package io.github.mangi.eta.ui.components.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import io.github.mangi.eta.ui.components.rememberWallpaperCompositeBackdrop
import io.github.mangi.eta.ui.components.chat.shell.LocalChatWallpaperBackdrop
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.BlendColorEntry
import top.yukonga.miuix.kmp.blur.BlurDefaults
import top.yukonga.miuix.kmp.blur.textureBlur
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun Modifier.scrollButtonFrost(messages: Backdrop?, dark: Boolean): Modifier {
    val colors = MiuixTheme.colorScheme
    if (messages == null) return background(colors.surfaceContainerHigh, CircleShape)
    val wallpaper = LocalChatWallpaperBackdrop.current
    val source = requireNotNull(rememberWallpaperCompositeBackdrop(messages, wallpaper))
    val tint = colors.surface.copy(alpha = if (dark) 0.52f else 0.48f)
    val blend = remember(tint) { listOf(BlendColorEntry(tint)) }
    return textureBlur(
        backdrop = source,
        shape = CircleShape,
        blurRadius = 16f,
        noiseCoefficient = 0f,
        colors = BlurDefaults.blurColors(blendColors = blend),
    )
}
