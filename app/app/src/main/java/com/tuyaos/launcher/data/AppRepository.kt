package com.tuyaos.launcher.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

data class InstalledApp(
    val packageName: String,
    val activityName: String,
    val label: String,
    val icon: ImageBitmap?,
    val isSystem: Boolean
)

class AppRepository(private val context: Context) {
    private val pm: PackageManager = context.packageManager
    private val iconCache = LruCache<String, ImageBitmap>(180)

    private val _apps = MutableStateFlow<List<InstalledApp>>(emptyList())
    val apps: StateFlow<List<InstalledApp>> = _apps.asStateFlow()

    suspend fun refresh() = withContext(Dispatchers.IO) {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = pm.queryIntentActivities(intent, PackageManager.MATCH_ALL)
        val selfPkg = context.packageName

        val list = resolved
            .filter { it.activityInfo.packageName != selfPkg }
            .distinctBy { it.activityInfo.packageName }
            .map { info ->
                val pkg = info.activityInfo.packageName
                val label = info.loadLabel(pm)?.toString()?.trim().orEmpty().ifEmpty { pkg }
                val cached = iconCache.get(pkg) ?: run {
                    val bmp = runCatching { drawableToImageBitmap(info.loadIcon(pm), 128) }.getOrNull()
                    if (bmp != null) iconCache.put(pkg, bmp)
                    bmp
                }
                val isSys = (info.activityInfo.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0
                InstalledApp(
                    packageName = pkg,
                    activityName = info.activityInfo.name,
                    label = label,
                    icon = cached,
                    isSystem = isSys
                )
            }
            .sortedBy { it.label.lowercase() }

        _apps.value = list
    }

    fun getApp(packageName: String): InstalledApp? =
        _apps.value.firstOrNull { it.packageName == packageName }

    fun launchApp(packageName: String): Boolean {
        val launchIntent = pm.getLaunchIntentForPackage(packageName) ?: return false
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        return runCatching {
            context.startActivity(launchIntent)
            true
        }.getOrDefault(false)
    }

    /**
     * 以「相邻」方式启动：Android 12L+ 上，全屏的调用方 Activity 会进入左右分屏，
     * 目标应用打开在它旁边（竖长条窗口）。不需要任何权限；调用方必须是前台的 Activity。
     */
    fun launchAppAdjacent(packageName: String): Boolean {
        val launchIntent = pm.getLaunchIntentForPackage(packageName) ?: return false
        launchIntent.addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT
        )
        return runCatching {
            context.startActivity(launchIntent)
            true
        }.getOrDefault(false)
    }

    /**
     * APP 竖屏：每次都打开一个新的帘幕页，由它把名单里的 App 相邻拉进左右分屏。
     * 不做「已经在分屏里就直接拉回前台」的复用——普通启动会把目标 App 单独拉成全屏，
     * 第二次打开就不再是竖长条了。残留的旧帘幕由新帘幕页负责收掉。
     */
    fun startCurtainFor(packageName: String, side: String): Boolean = runCatching {
        val intent = com.tuyaos.launcher.split.CurtainActivity.intent(context, packageName, side)
        // 不播窗口动画：帘幕页和桌面是同一张壁纸，少一次过渡闪动
        val opts = android.app.ActivityOptions.makeCustomAnimation(context, 0, 0).toBundle()
        context.startActivity(intent, opts)
        true
    }.getOrDefault(false)

    /** Pick sensible default pinned Dock apps on first launch (independent from Android stock launcher). */
    fun pickInitialDockApps(maxCount: Int): List<String> {
        val preferred = listOf(
            "com.tencent.mm",
            "com.xingin.xhs",
            "cn.wps.moffice_eng",
            "com.tuya.schedule",
            "com.qidian.QDReader",
            "com.android.chrome",
            "com.android.settings"
        )
        val available = _apps.value.map { it.packageName }.toSet()
        val chosen = preferred.filter { it in available }.toMutableList()
        if (chosen.size < maxCount) {
            for (app in _apps.value) {
                if (!app.isSystem && app.packageName !in chosen) {
                    chosen.add(app.packageName)
                    if (chosen.size >= maxCount) break
                }
            }
        }
        if (chosen.size < maxCount) {
            for (app in _apps.value) {
                if (app.packageName !in chosen) {
                    chosen.add(app.packageName)
                    if (chosen.size >= maxCount) break
                }
            }
        }
        return chosen.take(maxCount)
    }

    private fun drawableToImageBitmap(drawable: Drawable, targetPx: Int): ImageBitmap {
        if (drawable is BitmapDrawable && drawable.bitmap != null) {
            val src = drawable.bitmap
            val scaled = if (src.width > targetPx || src.height > targetPx) {
                Bitmap.createScaledBitmap(src, targetPx, targetPx, true)
            } else src
            return scaled.asImageBitmap()
        }
        val bmp = Bitmap.createBitmap(targetPx, targetPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        drawable.setBounds(0, 0, targetPx, targetPx)
        drawable.draw(canvas)
        return bmp.asImageBitmap()
    }
}
