package com.tuyaos.launcher.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.BitmapDrawable
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

/** 解码完成的一张图片：静态图给位图，GIF / 动态 WebP 给系统动画 Drawable（由 Compose 侧驱动播放） */
sealed interface LoadedPicture {
    val width: Int
    val height: Int

    data class Still(
        val bitmap: ImageBitmap,
        override val width: Int,
        override val height: Int
    ) : LoadedPicture

    data class Animated(
        val drawable: AnimatedImageDrawable,
        override val width: Int,
        override val height: Int
    ) : LoadedPicture
}

/**
 * 图片解码（只读浏览用）：
 * - 走系统 ImageDecoder：自动按 EXIF 方向摆正，原生支持 JPG / PNG / GIF / WebP / BMP / HEIF 等
 * - 长边压到 [MAX_EDGE_PX] 以内，兼顾放大后的清晰度与内存（1440 屏放大细看足够用）
 * - ImageDecoder 失败时回退 BitmapFactory
 */
object ImageLoader {
    private const val MAX_EDGE_PX = 3072

    /** 桌面缩略图缓存：键 = 路径|修改时间|边长，文件被改过后自动失效 */
    private val thumbnailCache = LruCache<String, ImageBitmap>(64)

    suspend fun load(file: File): LoadedPicture? = withContext(Dispatchers.IO) {
        try {
            val source = ImageDecoder.createSource(file)
            var infoW = 0
            var infoH = 0
            val drawable = ImageDecoder.decodeDrawable(source) { decoder, info, _ ->
                val (tw, th) = fitWithin(info.size.width, info.size.height, MAX_EDGE_PX)
                infoW = tw
                infoH = th
                if (tw != info.size.width || th != info.size.height) {
                    decoder.setTargetSize(tw, th)
                }
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
            when (drawable) {
                is AnimatedImageDrawable -> LoadedPicture.Animated(drawable, infoW, infoH)
                is BitmapDrawable -> drawable.bitmap?.let { LoadedPicture.Still(it.asImageBitmap(), it.width, it.height) }
                else -> null
            } ?: decodeFallback(file)
        } catch (e: Throwable) {
            decodeFallback(file)
        }
    }

    /** 桌面图标缩略图：长边压到 [edgePx]（带内存缓存） */
    suspend fun loadThumbnail(file: File, edgePx: Int): ImageBitmap? = withContext(Dispatchers.IO) {
        val key = "${file.absolutePath}|${file.lastModified()}|$edgePx"
        thumbnailCache.get(key)?.let { return@withContext it }
        val loaded = runCatching {
            val source = ImageDecoder.createSource(file)
            val bmp = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                val (tw, th) = fitWithin(info.size.width, info.size.height, edgePx)
                if (tw != info.size.width || th != info.size.height) {
                    decoder.setTargetSize(tw, th)
                }
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
            bmp.asImageBitmap()
        }.getOrElse {
            runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.absolutePath, bounds)
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                    null
                } else {
                    var sample = 1
                    while (max(bounds.outWidth, bounds.outHeight) / sample > edgePx) sample *= 2
                    BitmapFactory.decodeFile(
                        file.absolutePath,
                        BitmapFactory.Options().apply { inSampleSize = sample }
                    )?.asImageBitmap()
                }
            }.getOrNull()
        }
        if (loaded != null) thumbnailCache.put(key, loaded)
        loaded
    }

    private fun fitWithin(w: Int, h: Int, maxEdge: Int): Pair<Int, Int> {
        val longEdge = max(w, h)
        if (longEdge <= maxEdge || longEdge <= 0) return w to h
        val scale = maxEdge.toFloat() / longEdge
        return (w * scale).roundToInt().coerceAtLeast(1) to (h * scale).roundToInt().coerceAtLeast(1)
    }

    private fun decodeFallback(file: File): LoadedPicture? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / sample > MAX_EDGE_PX) sample *= 2
        val bmp = BitmapFactory.decodeFile(
            file.absolutePath,
            BitmapFactory.Options().apply { inSampleSize = sample }
        ) ?: return null
        LoadedPicture.Still(bmp.asImageBitmap(), bmp.width, bmp.height)
    }.getOrNull()
}
