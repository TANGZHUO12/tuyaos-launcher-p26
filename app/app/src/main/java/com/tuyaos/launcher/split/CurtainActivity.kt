package com.tuyaos.launcher.split

import android.app.ActivityOptions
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
 * - 应用在左（默认，单步）：帘幕页把目标应用相邻拉起，系统把帘幕页放在右侧主位，应用落在左侧。
 * - 应用在右（两步）：帘幕页先把自己的第二页相邻拉到左侧，再由第二页把目标应用相邻拉起；
 *   目标应用落到右侧、叠在第一页上面，第一页随即自己关闭。
 *
 * 成败判断一律用 Activity.isInMultiWindowMode() 实时查询，不依赖 onMultiWindowModeChanged 回调：
 * 第二页一出生就在分屏里，系统不会给它发「进入分屏」的回调（v1.52 就是因为等这个回调等不到，
 * 6 秒后误判失败，把应用全屏打开，表现为「过一会儿自动变回全屏」）。
 */
class CurtainActivity : ComponentActivity() {

    private enum class Role { PRIMARY, SECONDARY }

    private var role = Role.PRIMARY
    private var targetPackage: String? = null
    private var side = SIDE_LEFT

    /** 本页已经完成了自己该做的那次相邻启动 */
    private var launched = false

    private val handler = Handler(Looper.getMainLooper())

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
                val target = targetPackage ?: run { finish(); return }
                // 目标应用可能还在后台和上一次的帘幕分屏（例如按了 Home 又从桌面点它）：开一次新会话，
                // 旧帘幕随之收掉，再由本页把目标应用重新相邻拉进来——这样每次打开都是分屏。
                beginSession(target, side, self = this)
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
            if (role == Role.SECONDARY) launchTargetFromSecondary()
        } else if (launched) {
            // 本页离开了分屏：要么对面被关掉了 / 分隔线被拖到底，要么本页被目标应用顶了出来
            onCurtainLeftSplit()
            finish()
        }
    }

    override fun onStop() {
        super.onStop()
        // 「应用在右」的两步流程里，第一页被目标应用叠在上面之后会停下来；此时它的任务已经完成，直接关闭，
        // 免得留在微信后面，等微信关掉时又露出来。
        if (role == Role.PRIMARY && side == SIDE_RIGHT && launched) {
            onPrimaryStopped()
            finish()
        }
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        alive.remove(this)
        super.onDestroy()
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
            startActivity(launchIntent, noWindowAnimation())
            true
        }.getOrDefault(false)
        Log.i(TAG, "launch adjacent $target → $ok")
        if (!ok) {
            finish()
            return
        }
        scheduleFallback()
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
            startActivity(intent, noWindowAnimation())
            true
        }.getOrDefault(false)
        Log.i(TAG, "launch secondary curtain → $ok")
        if (!ok) {
            // 第二页拉不起来，退回单步摆法（应用落在左侧），总比打不开强
            launchTargetAdjacent()
        } else {
            scheduleFallback()
        }
    }

    private fun launchTargetFromSecondary() {
        if (launched) return
        launched = true
        handler.postDelayed({ launchTargetAdjacent() }, SECONDARY_DELAY_MS)
    }

    /** 不播本应用这边的窗口动画，分屏成形时少闪一下 */
    private fun noWindowAnimation(): Bundle? =
        ActivityOptions.makeCustomAnimation(this, 0, 0).toBundle()

    private fun hideSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.statusBars() or WindowInsetsCompat.Type.navigationBars())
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
        /** 相邻启动后这么久分屏仍未成形，视为失败（目标应用在别的分屏里时，搬过来要多花一点时间） */
        private const val FALLBACK_DELAY_MS = 6000L

        const val SIDE_LEFT = "left"
        const val SIDE_RIGHT = "right"

        /** 还活着的帘幕页（只在主线程访问） */
        private val alive: MutableSet<CurtainActivity> =
            Collections.newSetFromMap(WeakHashMap<CurtainActivity, Boolean>())

        // ===== 一次「从桌面打开名单里的应用」的会话状态，所有帘幕页共用 =====
        private var sessionTarget: String? = null
        private var sessionSide = SIDE_LEFT
        /** 「应用在右」流程里，第一页已被目标应用叠在上面 */
        private var primaryStopped = false
        /** 目标应用被拉起之后，有帘幕页离开了分屏（被目标应用顶了出来） */
        private var curtainLeftSplit = false

        private val sessionHandler = Handler(Looper.getMainLooper())
        private val sessionFallback = Runnable { runFallback() }

        private fun beginSession(target: String, side: String, self: CurtainActivity) {
            sessionHandler.removeCallbacks(sessionFallback)
            alive.toList().forEach { if (it !== self && !it.isFinishing) it.finish() }
            sessionTarget = target
            sessionSide = side
            primaryStopped = false
            curtainLeftSplit = false
        }

        private fun scheduleFallback() {
            sessionHandler.removeCallbacks(sessionFallback)
            sessionHandler.postDelayed(sessionFallback, FALLBACK_DELAY_MS)
        }

        /** 实时查一遍：分屏到底成没成；没成就退回普通全屏打开，别让用户停在帘幕上 */
        private fun runFallback() {
            val target = sessionTarget ?: return
            val anyInSplit = alive.any { !it.isFinishing && it.isInMultiWindowMode }
            val placed = anyInSplit &&
                (sessionSide != SIDE_RIGHT || primaryStopped || curtainLeftSplit)
            if (!placed) {
                Log.i(TAG, "split did not happen (inSplit=$anyInSplit primaryStopped=$primaryStopped " +
                    "curtainLeftSplit=$curtainLeftSplit), fallback to fullscreen launch")
                launchFullscreen(TuyaApp.instance, target)
                alive.toList().forEach { if (!it.isFinishing) it.finish() }
            } else {
                Log.i(TAG, "split in place (inSplit=$anyInSplit primaryStopped=$primaryStopped " +
                    "curtainLeftSplit=$curtainLeftSplit)")
            }
            sessionTarget = null
        }

        private fun onPrimaryStopped() {
            primaryStopped = true
        }

        private fun onCurtainLeftSplit() {
            curtainLeftSplit = true
        }

        private fun launchFullscreen(context: Context, packageName: String) {
            val launchIntent = context.packageManager.getLaunchIntentForPackage(packageName) ?: return
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            runCatching { context.startActivity(launchIntent) }
        }

        fun intent(context: Context, targetPackage: String, side: String): Intent =
            Intent(context, CurtainActivity::class.java)
                .putExtra(EXTRA_TARGET_PACKAGE, targetPackage)
                .putExtra(EXTRA_SIDE, side)
                // 每次都新开一个独立任务：目标应用可能还在和旧帘幕分屏，不能把新帘幕叠进旧任务
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
    }
}
