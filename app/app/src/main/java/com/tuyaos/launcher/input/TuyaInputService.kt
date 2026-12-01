package com.tuyaos.launcher.input

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.accessibility.AccessibilityEvent
import com.tuyaos.launcher.TuyaApp
import com.tuyaos.launcher.data.TuyaNotificationBus
import kotlin.math.abs
import kotlin.math.hypot

/**
 * 涂鸦OS 集成式核心输入服务：
 * 1. 全局监听实体键盘双击空格 → 退出任意全屏 App 返回涂鸦OS桌面
 * 2. 监听 P26 触控键盘（鼠标模式）高精 110Hz 相对位移与两指滚动/点击/长按/拖动/捏合
 * 3. 管理全局涂鸦手绘箭头光标叠加层（无提示字）
 * 4. 所有两指滑动注入均严格锚定在屏幕中央安全盒 [24%, 76%]，不触发系统边缘手势
 */
class TuyaInputService : AccessibilityService(), TouchpadActionCallback {

    private var cursorOverlay: CursorOverlayController? = null
    private var engine: TouchpadGestureEngine? = null

    private var lastSpaceDownMs: Long = 0L
    private var inTextInputContext: Boolean = false
    private var currentForegroundPackage: String = ""

    private var activeDragStartX: Float = 0f
    private var activeDragStartY: Float = 0f
    private var activeDragStarted: Boolean = false

    // 防止连续滚动手势互相打断：记录当前是否有滚动手势正在播放
    @Volatile
    private var scrollGestureBusy: Boolean = false

    private var screenW = 1440f
    private var screenH = 1440f

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this

        val dm = resources.displayMetrics
        screenW = dm.widthPixels.toFloat().coerceAtLeast(720f)
        screenH = dm.heightPixels.toFloat().coerceAtLeast(720f)

        applyServiceInputConfig(TuyaApp.instance.settings.config.value.touchpadEngineEnabled)

        cursorOverlay = CursorOverlayController(this).also {
            it.attach()
            val cfg = TuyaApp.instance.settings.config.value
            it.setCursorStyle(cfg.cursorStyle)
            it.setVisible(cfg.touchpadEngineEnabled && cfg.showVirtualCursor)
        }

        engine = TouchpadGestureEngine(
            screenWidth = screenW,
            screenHeight = screenH,
            configProvider = { TuyaApp.instance.settings.config.value },
            callback = this
        )
    }

    fun applyOverrideEnabled(enabled: Boolean) {
        applyServiceInputConfig(enabled)
        val show = enabled && TuyaApp.instance.settings.config.value.showVirtualCursor
        cursorOverlay?.setVisible(show)
    }

    private fun applyServiceInputConfig(overrideEnabled: Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
        runCatching {
            val info = serviceInfo ?: AccessibilityServiceInfo()
            info.motionEventSources = if (overrideEnabled) {
                InputDevice.SOURCE_MOUSE or InputDevice.SOURCE_TOUCHPAD
            } else 0
            serviceInfo = info
        }.onFailure {
            Log.w(TAG, "Failed to update serviceInfo motionEventSources", it)
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                event.packageName?.toString()?.let { currentForegroundPackage = it }
            }
            AccessibilityEvent.TYPE_VIEW_FOCUSED -> {
                val cls = event.className?.toString().orEmpty()
                inTextInputContext = cls.contains("EditText", ignoreCase = true) ||
                    cls.contains("TextInput", ignoreCase = true) ||
                    cls.contains("SearchAutoComplete", ignoreCase = true)
            }
        }
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        super.onDestroy()
        cursorOverlay?.detach()
        cursorOverlay = null
        engine = null
        if (instance === this) instance = null
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        val cfg = TuyaApp.instance.settings.config.value

        if (event.action == KeyEvent.ACTION_DOWN && event.keyCode != KeyEvent.KEYCODE_SPACE) {
            return false
        }

        if (!cfg.doubleSpaceEnabled || event.keyCode != KeyEvent.KEYCODE_SPACE) {
            return false
        }

        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            if (currentForegroundPackage == packageName) {
                lastSpaceDownMs = 0L
                return false
            }
            if (cfg.doubleSpaceIgnoreInTextInput && inTextInputContext) {
                lastSpaceDownMs = 0L
                return false
            }

            val now = SystemClock.uptimeMillis()
            val gap = now - lastSpaceDownMs
            if (lastSpaceDownMs > 0L && gap in 45L..cfg.doubleSpaceWindowMs) {
                lastSpaceDownMs = 0L
                performGlobalAction(GLOBAL_ACTION_HOME)
                return true
            } else {
                lastSpaceDownMs = now
            }
        }
        return false
    }

    override fun onMotionEvent(event: MotionEvent) {
        engine?.onMotionEvent(event)
    }

    // =========================================================================
    // TouchpadActionCallback → 纯净无提示字的触屏手势注入
    // =========================================================================
    override fun onCursorMoved(x: Float, y: Float) {
        val cfg = TuyaApp.instance.settings.config.value
        if (cfg.touchpadEngineEnabled && cfg.showVirtualCursor) {
            cursorOverlay?.updatePosition(x, y)
        }
    }

    // 水波纹配色：点击钴蓝 / 长按珊瑚 / 缩放薄荷
    private val rippleTap = 0xFF3B74A8.toInt()
    private val rippleLong = 0xFFD96B4B.toInt()
    private val rippleZoom = 0xFF349074.toInt()

    override fun onSingleTapInject(x: Float, y: Float) {
        cursorOverlay?.showRipple(rippleTap)
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 38L)
        dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
    }

    override fun onLongPressInject(x: Float, y: Float) {
        cursorOverlay?.showRipple(rippleLong)
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 560L)
        dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
    }

    override fun onTwoFingerDragStart(x: Float, y: Float) {
        activeDragStartX = x
        activeDragStartY = y
        activeDragStarted = true
    }

    override fun onTwoFingerDragMove(fromX: Float, fromY: Float, toX: Float, toY: Float) = Unit

    override fun onTwoFingerDragEnd(x: Float, y: Float) {
        if (!activeDragStarted) return
        activeDragStarted = false
        val endX = x.coerceIn(0f, screenW - 1f)
        val endY = y.coerceIn(0f, screenH - 1f)
        val dist = hypot(endX - activeDragStartX, endY - activeDragStartY)
        if (dist < 10f) return

        val path = Path().apply {
            moveTo(activeDragStartX, activeDragStartY)
            lineTo(activeDragStartX + 1f, activeDragStartY + 1f)
            lineTo(endX, endY)
        }
        val duration = (400L + (dist / 4f).toLong()).coerceIn(430L, 900L)
        val stroke = GestureDescription.StrokeDescription(path, 0L, duration)
        dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
    }

    override fun onPinchZoomInject(centerX: Float, centerY: Float, scaleFactor: Float) {
        val zoomIn = scaleFactor > 1f
        cursorOverlay?.showRipple(rippleZoom)
        val cx = centerX.coerceIn(240f, screenW - 240f)
        val cy = centerY.coerceIn(240f, screenH - 240f)
        val startOffset = if (zoomIn) 70f else 210f
        val endOffset = if (zoomIn) 220f else 65f

        val p1 = Path().apply {
            moveTo(cx - startOffset, cy - startOffset * 0.5f)
            lineTo(cx - endOffset, cy - endOffset * 0.5f)
        }
        val p2 = Path().apply {
            moveTo(cx + startOffset, cy + startOffset * 0.5f)
            lineTo(cx + endOffset, cy + endOffset * 0.5f)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(p1, 0L, 220L))
            .addStroke(GestureDescription.StrokeDescription(p2, 0L, 220L))
            .build()
        dispatchGesture(gesture, null, null)
    }

    override fun onVerticalScrollInject(
        anchorX: Float,
        anchorY: Float,
        deltaY: Float,
        flingVelocity: Float
    ) {
        if (scrollGestureBusy) return

        // 严格限制在屏幕中央安全盒 [24%, 76%]，绝不拉出系统顶部状态栏、底部多任务或侧边返回
        val safeMinX = screenW * 0.24f
        val safeMaxX = screenW * 0.76f
        val safeMinY = screenH * 0.24f
        val safeMaxY = screenH * 0.76f

        val ax = anchorX.coerceIn(safeMinX, safeMaxX)
        val ay = screenH * 0.50f
        val maxSpan = (safeMaxY - safeMinY) * 0.90f
        val totalDy = deltaY.coerceIn(-maxSpan, maxSpan)
        if (abs(totalDy) < 20f) return

        val startY = (ay - totalDy * 0.45f).coerceIn(safeMinY, safeMaxY)
        val endY = (startY + totalDy).coerceIn(safeMinY, safeMaxY)
        val path = Path().apply {
            moveTo(ax, startY)
            lineTo(ax, endY)
        }
        scrollGestureBusy = true
        val stroke = GestureDescription.StrokeDescription(path, 0L, 140L)
        val ok = dispatchGesture(
            GestureDescription.Builder().addStroke(stroke).build(),
            object : GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    scrollGestureBusy = false
                }
                override fun onCancelled(gestureDescription: GestureDescription?) {
                    scrollGestureBusy = false
                }
            },
            null
        )
        if (!ok) scrollGestureBusy = false
    }

    override fun onHorizontalScrollInject(
        anchorX: Float,
        anchorY: Float,
        deltaX: Float,
        flingVelocity: Float
    ) {
        // 光标悬停在右上角通知卡片上 + 两指右滑 → 直接消除通知
        val hitNotifKey = TuyaNotificationBus.hitTestBannerAt(anchorX, anchorY)
        if (hitNotifKey != null && deltaX > 18f) {
            TuyaNotificationBus.dismissNotification(hitNotifKey)
            return
        }

        if (scrollGestureBusy) return

        // 严格限制在屏幕中央安全盒 [24%, 76%]，绝不触发系统左右侧滑返回
        val safeMinX = screenW * 0.24f
        val safeMaxX = screenW * 0.76f
        val safeMinY = screenH * 0.24f
        val safeMaxY = screenH * 0.76f

        val ax = screenW * 0.50f
        val ay = anchorY.coerceIn(safeMinY, safeMaxY)
        val maxSpan = (safeMaxX - safeMinX) * 0.90f
        val totalDx = deltaX.coerceIn(-maxSpan, maxSpan)
        if (abs(totalDx) < 20f) return

        val startX = (ax - totalDx * 0.45f).coerceIn(safeMinX, safeMaxX)
        val endX = (startX + totalDx).coerceIn(safeMinX, safeMaxX)
        val path = Path().apply {
            moveTo(startX, ay)
            lineTo(endX, ay)
        }
        scrollGestureBusy = true
        val stroke = GestureDescription.StrokeDescription(path, 0L, 140L)
        val ok = dispatchGesture(
            GestureDescription.Builder().addStroke(stroke).build(),
            object : GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    scrollGestureBusy = false
                }
                override fun onCancelled(gestureDescription: GestureDescription?) {
                    scrollGestureBusy = false
                }
            },
            null
        )
        if (!ok) scrollGestureBusy = false
    }

    override fun onDebugLog(message: String) {
        Log.i(TAG, message)
    }

    fun updateCursorVisibility(visible: Boolean) {
        cursorOverlay?.setVisible(visible)
    }

    fun updateCursorStyle(style: String) {
        cursorOverlay?.setCursorStyle(style)
    }

    companion object {
        private const val TAG = "TuyaInput"
        @Volatile
        var instance: TuyaInputService? = null
            private set
    }
}
