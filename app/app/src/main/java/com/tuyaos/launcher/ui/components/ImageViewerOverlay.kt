package com.tuyaos.launcher.ui.components

import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tuyaos.launcher.data.DesktopRepository
import com.tuyaos.launcher.data.ImageLoader
import com.tuyaos.launcher.data.LoadedPicture
import com.tuyaos.launcher.ui.theme.LocalTuyaPalette
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private const val IMAGE_MAX_SCALE = 6f
private const val IMAGE_DOUBLE_TAP_SCALE = 2.5f

/**
 * 内置只读图片浏览浮窗（JPG / PNG / GIF / WebP / BMP / HEIF 等）：
 * - 不跳出启动器、不可编辑；GIF / 动态 WebP 原样播放
 * - 双指张合连续缩放（1x ~ 6x）并拖动，双击在「适应窗口 / 放大」间切换
 */
@Composable
fun ImageViewerOverlay(
    file: File,
    onOpenWithSystem: (File) -> Unit,
    onClose: () -> Unit
) {
    val palette = LocalTuyaPalette.current
    val colors = TuyaWindowColors.current()

    var picture by remember(file.absolutePath) { mutableStateOf<LoadedPicture?>(null) }
    var failed by remember(file.absolutePath) { mutableStateOf(false) }
    var scale by remember(file.absolutePath) { mutableFloatStateOf(1f) }
    var offset by remember(file.absolutePath) { mutableStateOf(Offset.Zero) }
    var viewport by remember { mutableStateOf(IntSize.Zero) }

    LaunchedEffect(file.absolutePath) {
        failed = false
        val loaded = ImageLoader.load(file)
        if (loaded == null) failed = true else picture = loaded
        scale = 1f
        offset = Offset.Zero
    }

    // 图片按 ContentScale.Fit 居中后的显示尺寸（未缩放时）
    val fitSize = remember(picture, viewport) {
        val p = picture
        if (p == null || p.width <= 0 || p.height <= 0 || viewport.width == 0 || viewport.height == 0) {
            IntSize.Zero
        } else {
            val s = min(viewport.width.toFloat() / p.width, viewport.height.toFloat() / p.height)
            IntSize(max(1, (p.width * s).roundToInt()), max(1, (p.height * s).roundToInt()))
        }
    }

    fun clampOffset(target: Offset, s: Float): Offset {
        val maxX = max(0f, (fitSize.width * s - viewport.width) / 2f)
        val maxY = max(0f, (fitSize.height * s - viewport.height) / 2f)
        return Offset(target.x.coerceIn(-maxX, maxX), target.y.coerceIn(-maxY, maxY))
    }

    fun resetView() {
        scale = 1f
        offset = Offset.Zero
    }

    fun zoomAround(tap: Offset, targetScale: Float) {
        val center = Offset(viewport.width / 2f, viewport.height / 2f)
        scale = targetScale
        offset = clampOffset((center - tap) * (targetScale - 1f), targetScale)
    }

    val transformState = rememberTransformableState { zoomChange, panChange, _ ->
        val next = (scale * zoomChange).coerceIn(1f, IMAGE_MAX_SCALE)
        scale = next
        offset = if (next <= 1.001f) Offset.Zero else clampOffset(offset + panChange, next)
    }

    TuyaFloatingWindow(
        title = file.name,
        badge = "IMG",
        badgeColor = palette.accentMint,
        onDismiss = onClose,
        titleTrailing = {
            val p = picture
            if (p != null) {
                Text(
                    text = "${p.width} × ${p.height}",
                    color = palette.inkSecondary,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    softWrap = false
                )
            }
        },
        headerActions = {
            TuyaWindowChip(
                label = "适应",
                bg = if (scale <= 1.001f) palette.accentCobalt else colors.chipBg,
                border = palette.accentCobalt.copy(alpha = 0.75f),
                textColor = if (scale <= 1.001f) Color.White else palette.inkPrimary,
                onClick = { resetView() }
            )
            Spacer(Modifier.width(5.dp))
            TuyaWindowChip(
                label = "关闭",
                bg = palette.accentCoral.copy(alpha = 0.18f),
                border = palette.accentCoral.copy(alpha = 0.72f),
                textColor = palette.inkPrimary,
                onClick = onClose
            )
        },
        toolbar = {
            Text(
                text = "${(scale * 100f).roundToInt()}%",
                color = colors.muted,
                fontSize = 9.5.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "双指缩放 · 双击放大 / 复位 · 放大后可拖动",
                color = colors.muted,
                fontSize = 9.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        footer = {
            val ext = file.extension.uppercase()
            TuyaFooterText("${DesktopRepository.formatFileSize(file.length())} · $ext · 只读浏览")
            TuyaFooterLink("外部打开 ↗") { onOpenWithSystem(file) }
        }
    ) {
        when {
            failed -> Column(
                modifier = Modifier.align(Alignment.Center).padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("无法解码这张图片", color = palette.accentCoral, fontSize = 12.sp, textAlign = TextAlign.Center)
                TuyaWindowChip(
                    label = "使用其他应用打开",
                    bg = colors.headerBg,
                    border = palette.inkBorder,
                    textColor = palette.inkPrimary,
                    onClick = { onOpenWithSystem(file) }
                )
            }

            else -> Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clipToBounds()
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        translationX = offset.x
                        translationY = offset.y
                    }
                    .transformable(transformState)
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onDoubleTap = { tap ->
                                if (scale > 1.001f) resetView() else zoomAround(tap, IMAGE_DOUBLE_TAP_SCALE)
                            }
                        )
                    }
                    .onSizeChanged { viewport = it },
                contentAlignment = Alignment.Center
            ) {
                when (val p = picture) {
                    null -> Text("读取中…", color = colors.muted, fontSize = 12.sp)
                    is LoadedPicture.Still -> Image(
                        bitmap = p.bitmap,
                        contentDescription = file.name,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                    is LoadedPicture.Animated -> AnimatedDrawableBox(
                        drawable = p.drawable,
                        pictureWidth = p.width,
                        pictureHeight = p.height,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
    }
}

/**
 * 用系统 AnimatedImageDrawable 逐帧播放 GIF / 动态 WebP：
 * Drawable 回调里只递增一个状态，DrawScope 里读它 → 换帧时仅重绘不重组；绘制时按 Fit 等比居中。
 */
@Composable
private fun AnimatedDrawableBox(
    drawable: AnimatedImageDrawable,
    pictureWidth: Int,
    pictureHeight: Int,
    modifier: Modifier
) {
    var frameTick by remember(drawable) { mutableLongStateOf(0L) }

    DisposableEffect(drawable) {
        val callback = object : Drawable.Callback {
            override fun invalidateDrawable(who: Drawable) {
                frameTick++
            }

            override fun scheduleDrawable(who: Drawable, what: Runnable, `when`: Long) = Unit

            override fun unscheduleDrawable(who: Drawable, what: Runnable) = Unit
        }
        drawable.callback = callback
        drawable.setVisible(true, true)
        drawable.start()
        onDispose {
            drawable.stop()
            drawable.setVisible(false, false)
            drawable.callback = null
        }
    }

    Canvas(modifier = modifier) {
        @Suppress("UNUSED_VARIABLE") val tick = frameTick
        drawAnimatedFit(drawable, pictureWidth, pictureHeight)
    }
}

private fun DrawScope.drawAnimatedFit(drawable: Drawable, picW: Int, picH: Int) {
    if (size.width <= 0f || size.height <= 0f || picW <= 0 || picH <= 0) return
    val s = min(size.width / picW, size.height / picH)
    val dw = picW * s
    val dh = picH * s
    val left = ((size.width - dw) / 2f).roundToInt()
    val top = ((size.height - dh) / 2f).roundToInt()
    drawable.setBounds(left, top, left + dw.roundToInt(), top + dh.roundToInt())
    drawable.draw(drawContext.canvas.nativeCanvas)
}
