package com.tuyaos.launcher.ui.components

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import com.tuyaos.launcher.R
import com.tuyaos.launcher.data.TuyaConfig
import com.tuyaos.launcher.data.WallpaperRepository
import java.io.File

/**
 * 桌面当前使用的壁纸（内置浅 / 暗涂鸦壁纸，或用户添加的自定义壁纸）。
 * 桌面本体和「APP 竖屏」帘幕共用：帘幕预设选「跟随桌面」时，帘幕显示的就是这张。
 */
@Composable
fun DesktopWallpaper(activeWallpaperId: String, modifier: Modifier = Modifier) {
    val customBitmap = remember(activeWallpaperId) {
        if (activeWallpaperId.startsWith(WallpaperRepository.CUSTOM_PREFIX)) {
            val path = activeWallpaperId.removePrefix(WallpaperRepository.CUSTOM_PREFIX)
            runCatching {
                val f = File(path)
                if (f.exists()) BitmapFactory.decodeFile(path)?.asImageBitmap() else null
            }.getOrNull()
        } else null
    }
    if (customBitmap != null) {
        Image(
            bitmap = customBitmap,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier
        )
    } else {
        val resId = if (activeWallpaperId == WallpaperRepository.BUILTIN_DARK) {
            R.drawable.wallpaper_dark
        } else {
            R.drawable.wallpaper_light
        }
        Image(
            painter = painterResource(resId),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier
        )
    }
}

/** 一套帘幕壁纸预设 */
data class CurtainPreset(
    val id: String,
    val label: String,
    val resId: Int,
    /** 本身就是深色底 */
    val dark: Boolean
)

/**
 * 帘幕壁纸预设：全部由 LibTV（Seedream 5.5）按同一配方生成的素雅时尚涂鸦风，竖构图。
 * [FOLLOW_DESKTOP] 表示跟随桌面当前壁纸。
 */
object CurtainPresets {
    const val FOLLOW_DESKTOP = "auto"

    val all: List<CurtainPreset> = listOf(
        CurtainPreset("plain", "素纸", R.drawable.curtain_plain, false),
        CurtainPreset("cobalt", "钴蓝", R.drawable.curtain_cobalt, false),
        CurtainPreset("coral", "珊瑚", R.drawable.curtain_coral, false),
        CurtainPreset("mustard", "芥末", R.drawable.curtain_mustard, false),
        CurtainPreset("mint", "薄荷", R.drawable.curtain_mint, false),
        CurtainPreset("ink", "墨线", R.drawable.curtain_ink, false),
        CurtainPreset("night", "夜纸", R.drawable.curtain_night, true)
    )

    fun find(id: String): CurtainPreset? = all.firstOrNull { it.id == id }
}

/**
 * 「APP 竖屏」帘幕：分屏时另一侧显示的壁纸。纯壁纸、无文字、无按钮；
 * 深色主题下给浅色壁纸压一层暗色，让它和整体配色一致。
 */
@Composable
fun CurtainScreen(config: TuyaConfig) {
    val preset = CurtainPresets.find(config.portraitCurtainPreset)
    Box(modifier = Modifier.fillMaxSize()) {
        if (preset == null) {
            DesktopWallpaper(activeWallpaperId = config.activeWallpaperId, modifier = Modifier.fillMaxSize())
        } else {
            Image(
                painter = painterResource(preset.resId),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
        if (config.darkTheme && (preset == null || !preset.dark)) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.30f))
            )
        }
    }
}
