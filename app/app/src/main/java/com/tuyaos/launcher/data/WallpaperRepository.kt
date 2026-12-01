package com.tuyaos.launcher.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.math.min

/**
 * 涂鸦OS 壁纸仓库：
 * - 支持内置浅/暗涂鸦壁纸
 * - 支持用户从相册/文件导入任意自定义壁纸，自动居中裁切为 1440x1440 WebP 缓存到私有目录
 */
class WallpaperRepository(
    private val context: Context,
    private val settings: TuyaSettings
) {
    private val wallpaperDir: File by lazy {
        File(context.filesDir, "custom_wallpapers").apply { if (!exists()) mkdirs() }
    }

    suspend fun importWallpaperFromUri(uri: Uri): String? = withContext(Dispatchers.IO) {
        runCatching {
            val rawBitmap = context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream)
            } ?: return@withContext null

            val side = min(rawBitmap.width, rawBitmap.height).coerceAtLeast(1)
            val startX = (rawBitmap.width - side) / 2
            val startY = (rawBitmap.height - side) / 2
            val cropped = Bitmap.createBitmap(rawBitmap, startX, startY, side, side)
            val scaled = if (side > 1440) {
                Bitmap.createScaledBitmap(cropped, 1440, 1440, true)
            } else cropped

            val file = File(wallpaperDir, "wp_${UUID.randomUUID().toString().take(8)}.webp")
            FileOutputStream(file).use { out ->
                scaled.compress(Bitmap.CompressFormat.WEBP_LOSSY, 92, out)
            }

            if (scaled !== cropped) scaled.recycle()
            if (cropped !== rawBitmap) cropped.recycle()
            rawBitmap.recycle()

            val id = "$CUSTOM_PREFIX${file.absolutePath}"
            settings.update { cfg ->
                cfg.copy(
                    customWallpapers = (listOf(file.absolutePath) + cfg.customWallpapers).distinct(),
                    activeWallpaperId = id
                )
            }
            id
        }.getOrNull()
    }

    suspend fun deleteCustomWallpaper(path: String) = withContext(Dispatchers.IO) {
        runCatching { File(path).delete() }
        val customId = "$CUSTOM_PREFIX$path"
        settings.update { cfg ->
            val nextList = cfg.customWallpapers.filterNot { it == path }
            val nextActive = if (cfg.activeWallpaperId == customId) {
                if (cfg.darkTheme) BUILTIN_DARK else BUILTIN_LIGHT
            } else cfg.activeWallpaperId
            cfg.copy(customWallpapers = nextList, activeWallpaperId = nextActive)
        }
    }

    companion object {
        const val BUILTIN_LIGHT = "builtin_light"
        const val BUILTIN_DARK = "builtin_dark"
        const val CUSTOM_PREFIX = "custom:"
    }
}
