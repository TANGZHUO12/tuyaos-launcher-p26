package com.tuyaos.launcher.split

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.tuyaos.launcher.TuyaApp
import com.tuyaos.launcher.ui.components.CurtainScreen
import com.tuyaos.launcher.ui.theme.TuyaTheme
import java.util.Collections
import java.util.WeakHashMap

/**
 * 「APP 竖屏」帘幕页：分屏时另一侧显示的壁纸。
 *
 * Android 12L+ 允许一个全屏的普通 Activity 用 FLAG_ACTIVITY_LAUNCH_ADJACENT 把另一个应用拉到旁边、
 * 自己进入左右分屏，不需要任何权限；HOME 类型的任务不能当分屏的一侧，所以由这个普通 Activity 当调用方。
 *
 * 两种摆法：
 * - 应用在左（系统默认）：帘幕页（在右侧）直接把目标应用相邻拉起。
 * - 应用在右：帘幕页先把自己的「第二页」相邻拉到左侧，再由第二页把目标应用相邻拉起，
 *   目标应用落到右侧、顶替第一页。
 *
 * 对面那一侧被关掉（或分隔线被拖到底）后帘幕页会变成全屏，此时自动关闭回到桌面。
 */
class CurtainActivity : ComponentActivity() {

    private enum class Role { PRIMARY, SECONDARY }

    private var role = Role.PRIMARY
    private var targetPackage: String? = null
    private var side = SIDE_LEFT

    /** 已经发起过相邻启动 */
    private var launched = false
    /** 进入过分屏 */
    private var wasInSplit = false

    private val handler = Handler(Looper.getMainLooper())

    private val fallbackRunnable = Runnable {
        // 始终没有进入分屏（例如目标应用不支持分屏）：退回普通全屏打开，别让用户停在帘幕上
        if (!wasInSplit && !isFinishing) {
            Log.i(TAG, "split did not happen, fallback to fullscreen launch")
            launchTargetFullscreen()
            finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        role = if (intent?.getStringExtra(EXTRA_ROLE) == ROLE_SECONDARY) Role.SECONDARY else Role.PRIMARY
        targetPackage = intent?.getStringExtra(EXTRA_TARGET_PACKAGE)
        side = intent?.getStringExtra(EXTRA_SIDE) ?: SIDE_LEFT
        launched = savedInstanceState?.getBoolean(STATE_LAUNCHED) ?: false
        alive.add(this)

        hideSystemBars()
        setContent {
            val config by TuyaApp.instance.settings.config.collectAsState()
            TuyaTheme(darkTheme = config.darkTheme) {
                CurtainScreen(config = config)
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean(STATE_LAUNCHED, launched)
        super.onSaveInstanceState(outState)
    }

    override fun onResume() {
        super.onResume()
        if (launched) return
        when (role) {
            Role.PRIMARY -> {
                launched = true
                // 目标应用可能还在后台和上一次的帘幕分屏（例如按了 Home 又从桌面点它）。
                // 先把旧帘幕收掉，旧分屏随之解散，再由本页把目标应用重新相邻拉进来——这样每次打开都是分屏。
                alive.filter { it !== this }.forEach { it.finish() }
                handler.postDelayed({
                    if (side == SIDE_RIGHT) launchSecondary() else launchTargetAdjacent()
                }, PRIMARY_DELAY_MS)
            }
            Role.SECONDARY -> if (isInMultiWindowMode) launchTargetFromSecondary()
        }
    }

    override fun onMultiWindowModeChanged(isInMultiWindowMode: Boolean, newConfig: Configuration) {
        super.onMultiWindowModeChanged(isInMultiWindowMode, newConfig)
        if (isInMultiWindowMode) {
            wasInSplit = true
            if (role == Role.SECONDARY) launchTargetFromSecondary()
        } else if (wasInSplit) {
            // 不再处于分屏：要么对面被关掉了，要么本页被目标应用顶替 / 被挪出了分屏
            finish()
        }
    }

    private fun launchTargetAdjacent() {
        val target = targetPackage
        val launchIntent = target?.let { packageManager.getLaunchIntentForPackage(it) }
        if (launchIntent == null) {
            finish()
            return
        }
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT)
        val ok = runCatching {
            startActivity(launchIntent)
            true
        }.getOrDefault(false)
        Log.i(TAG, "launch adjacent $target → $ok")
        if (!ok) {
            launchTargetFullscreen()
            finish()
            return
        }
        handler.postDelayed(fallbackRunnable, FALLBACK_DELAY_MS)
    }

    private fun launchSecondary() {
        val target = targetPackage ?: run { finish(); return }
        val intent = Intent(this, CurtainActivity::class.java)
            .putExtra(EXTRA_ROLE, ROLE_SECONDARY)
            .putExtra(EXTRA_TARGET_PACKAGE, target)
            .addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_MULTIPLE_TASK or
                    Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT
            )
        val ok = runCatching {
            startActivity(intent)
            true
        }.getOrDefault(false)
        Log.i(TAG, "launch secondary curtain → $ok")
        if (!ok) {
            launchTargetAdjacent()
        } else {
            handler.postDelayed(fallbackRunnable, FALLBACK_DELAY_MS)
        }
    }

    private fun launchTargetFromSecondary() {
        if (launched) return
        launched = true
        handler.postDelayed({ launchTargetAdjacent() }, SECONDARY_DELAY_MS)
    }

    private fun launchTargetFullscreen() {
        val target = targetPackage ?: return
        val launchIntent = packageManager.getLaunchIntentForPackage(target) ?: return
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        runCatching { startActivity(launchIntent) }
    }

    private fun hideSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.statusBars() or WindowInsetsCompat.Type.navigationBars())
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        alive.remove(this)
        super.onDestroy()
    }

    companion object {
        private const val TAG = "TuyaCurtain"
        private const val EXTRA_TARGET_PACKAGE = "target_package"
        private const val EXTRA_ROLE = "role"
        private const val EXTRA_SIDE = "side"
        private const val ROLE_SECONDARY = "secondary"
        private const val STATE_LAUNCHED = "launched"

        /** 等自己的窗口画出来再发起相邻启动 */
        private const val PRIMARY_DELAY_MS = 350L
        private const val SECONDARY_DELAY_MS = 350L
        /** 相邻启动后这么久还没进入分屏，视为失败（目标应用在别的分屏里时，搬过来要多花一点时间） */
        private const val FALLBACK_DELAY_MS = 6000L

        const val SIDE_LEFT = "left"
        const val SIDE_RIGHT = "right"

        /** 还活着的帘幕页（主线程访问），新帘幕启动时用来把残留的旧帘幕收掉 */
        private val alive: MutableSet<CurtainActivity> =
            Collections.newSetFromMap(WeakHashMap<CurtainActivity, Boolean>())

        fun intent(context: Context, targetPackage: String, side: String): Intent =
            Intent(context, CurtainActivity::class.java)
                .putExtra(EXTRA_TARGET_PACKAGE, targetPackage)
                .putExtra(EXTRA_SIDE, side)
                // 每次都新开一个独立任务：目标应用可能还在和旧帘幕分屏，不能把新帘幕叠进旧任务
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
    }
}
