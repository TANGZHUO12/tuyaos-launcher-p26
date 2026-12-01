package com.tuyaos.launcher.input

import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import com.tuyaos.launcher.data.TuyaConfig
import kotlin.math.abs

/**
 * 全局光标状态总线：让左侧 Dock 栏与右上角通知卡片实时感知涂鸦光标位置。
 */
object CursorStateBus {
    @Volatile
    var x: Float = 720f
    @Volatile
    var y: Float = 648f
    @Volatile
    var visible: Boolean = false
    @Volatile
    var lastMoveTimestampMs: Long = 0L

    private val listeners = mutableListOf<(Float, Float, Boolean) -> Unit>()

    fun addListener(listener: (Float, Float, Boolean) -> Unit) {
        synchronized(listeners) { listeners.add(listener) }
    }

    fun removeListener(listener: (Float, Float, Boolean) -> Unit) {
        synchronized(listeners) { listeners.remove(listener) }
    }

    fun publish(nx: Float, ny: Float, isVisible: Boolean) {
        x = nx
        y = ny
        visible = isVisible
        lastMoveTimestampMs = SystemClock.uptimeMillis()
        val snapshot = synchronized(listeners) { listeners.toList() }
        snapshot.forEach { it(nx, ny, isVisible) }
    }
}

interface TouchpadActionCallback {
    fun onCursorMoved(x: Float, y: Float)
    fun onSingleTapInject(x: Float, y: Float)
    fun onLongPressInject(x: Float, y: Float)
    fun onTwoFingerDragStart(x: Float, y: Float)
    fun onTwoFingerDragMove(fromX: Float, fromY: Float, toX: Float, toY: Float)
    fun onTwoFingerDragEnd(x: Float, y: Float)
    fun onPinchZoomInject(centerX: Float, centerY: Float, scaleFactor: Float)
    fun onVerticalScrollInject(anchorX: Float, anchorY: Float, deltaY: Float, flingVelocity: Float)
    fun onHorizontalScrollInject(anchorX: Float, anchorY: Float, deltaX: Float, flingVelocity: Float)
    fun onDebugLog(message: String)
}

/**
 * P26 黑莓触控键盘（鼠标模式）高精跟手引擎：
 * - 单指移动：直接消费系统 110Hz 高精浮点相对位移 AXIS_RELATIVE_X / AXIS_RELATIVE_Y，
 *   不再叠加二次非线性加速或滞后滤波，匀速滑即匀速走，永不撞墙丢失，首帧绝不瞬移到屏外。
 * - 两指滑动（ACTION_SCROLL）：累积平滑转换为屏幕中央安全区 [24%, 76%] 的触屏上下/左右滑动。
 * - 单指轻点两下（左键双击）：触屏单指轻点。
 * - 双指轻点（系统右键 BUTTON_SECONDARY）：触屏单指长按。
 * - 双指捏合/张开（CLASSIFICATION_PINCH）：以当前光标为中心的双指缩放。
 * - 实体键盘与触控板在 P26 上是同一块物理面，指腹滑动时压到键帽会被系统判定为按键，
 *   因此不设"打字防误触"屏蔽窗口，否则滑动事件会被大量丢弃导致忽灵敏忽迟钝。
 */
class TouchpadGestureEngine(
    private val screenWidth: Float,
    private val screenHeight: Float,
    private val configProvider: () -> TuyaConfig,
    private val callback: TouchpadActionCallback
) {
    private var cursorX = screenWidth * 0.5f
    private var cursorY = screenHeight * 0.45f

    // 备用绝对坐标追踪（仅在设备未报 AXIS_RELATIVE_* 时兜底）
    private var prevAbsX = Float.NaN
    private var prevAbsY = Float.NaN

    // ===== 1€ 自适应滤波器（横竖各一个，抬手后重置）=====
    // 参数按"每帧位移"量级调：正常滑一帧约 3~15px，抖动约 0.5~2px。
    // X 轴精度好，少滤一点保持跟手；Y 轴抖动大，多滤一点。
    // 注：minCutoff 调高到 3.5/2.0 试过（为了治短途不动），实机反馈整体手感变差，已回退。
    private val filterX = OneEuroFilter(minCutoff = 1.2f, beta = 0.9f)
    private val filterY = OneEuroFilter(minCutoff = 0.8f, beta = 0.5f)
    private var lastMoveMs = 0L

    companion object {
        // 起手补偿系数：第一个事件的位移放大倍数，补回系统吃掉的起手量
        private const val STARTUP_BOOST = 1.6f
        // 单指轻点两下的判定窗口
        private const val DOUBLE_TAP_WINDOW_MS = 270L
    }

    // 单指轻点两下 / 拖拽状态
    private var lastPrimaryUpMs = 0L
    private var primaryDownMs = 0L
    private var primaryPressed = false
    private var primaryDragged = false
    private var primaryDownCursorX = 0f
    private var primaryDownCursorY = 0f

    // 两指滑动累积器（把高频 ACTION_SCROLL 合并成丝滑不打断的触屏滑动）
    private var accumScrollV = 0f
    private var accumScrollH = 0f
    private var lastScrollDispatchMs = 0L

    fun getCursorPosition(): Pair<Float, Float> = cursorX to cursorY

    fun setCursorPosition(x: Float, y: Float) {
        cursorX = x.coerceIn(0f, screenWidth - 8f)
        cursorY = y.coerceIn(0f, screenHeight - 8f)
        CursorStateBus.publish(cursorX, cursorY, true)
        callback.onCursorMoved(cursorX, cursorY)
    }

    fun onMotionEvent(event: MotionEvent) {
        val cfg = configProvider()
        if (!cfg.touchpadEngineEnabled) return

        // 严格过滤：绝不处理主屏幕手指直触 (SOURCE_TOUCHSCREEN)
        val src = event.source
        val isMouse = (src and InputDevice.SOURCE_MOUSE) == InputDevice.SOURCE_MOUSE
        val isTouchpad = (src and InputDevice.SOURCE_TOUCHPAD) == InputDevice.SOURCE_TOUCHPAD
        if (!isMouse && !isTouchpad) return

        val nowMs = SystemClock.uptimeMillis()

        if (cfg.touchpadDebugLog) {
            callback.onDebugLog(
                "act=${MotionEvent.actionToString(event.actionMasked)} " +
                    "rel=(${event.getAxisValue(MotionEvent.AXIS_RELATIVE_X)},${event.getAxisValue(MotionEvent.AXIS_RELATIVE_Y)}) " +
                    "v=${event.getAxisValue(MotionEvent.AXIS_VSCROLL)} h=${event.getAxisValue(MotionEvent.AXIS_HSCROLL)} " +
                    "btn=0x${Integer.toHexString(event.buttonState)} cls=${event.classification}"
            )
        }

        when (event.actionMasked) {
            MotionEvent.ACTION_HOVER_MOVE, MotionEvent.ACTION_MOVE -> {
                handlePointerMove(event, cfg)
            }

            MotionEvent.ACTION_SCROLL -> {
                handleTwoFingerScroll(event, cfg, nowMs)
            }

            MotionEvent.ACTION_BUTTON_PRESS -> {
                handleButtonPress(event, nowMs)
            }

            MotionEvent.ACTION_BUTTON_RELEASE -> {
                handleButtonRelease(event, nowMs)
            }

            else -> {
                if (event.classification == MotionEvent.CLASSIFICATION_PINCH) {
                    val scale = event.getAxisValue(MotionEvent.AXIS_GESTURE_PINCH_SCALE_FACTOR)
                    if (scale > 0.1f && abs(scale - 1f) > 0.08f) {
                        callback.onPinchZoomInject(cursorX, cursorY, scale)
                    }
                }
            }
        }
    }

    private fun handlePointerMove(event: MotionEvent, cfg: TuyaConfig) {
        val nowMs = SystemClock.uptimeMillis()

        // 抬手超过 90ms 再动视为新的一下滑动，重置滤波状态。
        // 注意：必须先判断再更新 lastMoveMs，否则差值永远是 0，永远不会重置
        // （这个 bug 会让 prevDeriv 在连续滑动时无限累积，表现为"越用越钝"）。
        val isNewStroke = nowMs - lastMoveMs > 90L
        lastMoveMs = nowMs

        // 优先使用 110Hz 系统原生相对位移 AXIS_RELATIVE_X / Y（高精度、线性、永不撞墙丢失）
        var dx = event.getAxisValue(MotionEvent.AXIS_RELATIVE_X)
        var dy = event.getAxisValue(MotionEvent.AXIS_RELATIVE_Y)

        if (dx == 0f && dy == 0f) {
            val ax = event.x
            val ay = event.y
            if (!prevAbsX.isNaN() && !prevAbsY.isNaN()) {
                val candDx = ax - prevAbsX
                val candDy = ay - prevAbsY
                // 过滤系统指针跳变（单帧 > 220px 视为异常跳点，不瞬移）
                if (abs(candDx) < 220f && abs(candDy) < 220f) {
                    dx = candDx
                    dy = candDy
                }
            }
            prevAbsX = ax
            prevAbsY = ay
        } else {
            prevAbsX = event.x
            prevAbsY = event.y
        }

        if (dx == 0f && dy == 0f) return

        // ---- 1€ 自适应滤波压"歪"且不拖尾 ----
        // 固定强度低通滤波的问题：拖尾感重。1€ 滤波器按速度自适应：
        //   慢速滑动 → 强滤波，压住 Y 轴抖动（治歪）
        //   快速滑动 → 滤波弱到接近直通，没有滞后（治拖）
        // 作用在"每帧位移"上，位移本身就代表速度，正好匹配。
        val eventNs = event.eventTime * 1_000_000L
        if (isNewStroke) {
            filterX.reset()
            filterY.reset()
        }
        // 起手补偿：系统在手指刚落下时会吃掉前一两个事件来判定"滑动 vs 误触"，
        // 这部分位移永远到不了这里。既然知道被吃了，就在第一个事件上补回来一部分。
        val startupBoost = if (isNewStroke) STARTUP_BOOST else 1f
        dx = filterX.filter(dx * startupBoost, eventNs)
        dy = filterY.filter(dy * startupBoost, eventNs)

        // P26 键盘是 3.57:1 的扁长形，手指上下滑同样的物理距离，Y 轴上报的位移只有 X 轴的约 28%，
        // 所以 Y 轴需要单独补偿（固件 .idc 里的 Point_Y_Out_Scale 在鼠标模式路径上未必生效）。
        val gain = cfg.pointerSpeed.coerceIn(0.35f, 6f)
        val gainY = gain * cfg.verticalGain.coerceIn(0.5f, 6f)
        val prevX = cursorX
        val prevY = cursorY
        cursorX = (cursorX + dx * gain).coerceIn(0f, screenWidth - 8f)
        cursorY = (cursorY + dy * gainY).coerceIn(0f, screenHeight - 8f)

        CursorStateBus.publish(cursorX, cursorY, true)
        callback.onCursorMoved(cursorX, cursorY)

        if (primaryPressed) {
            val totalMoved = abs(cursorX - primaryDownCursorX) + abs(cursorY - primaryDownCursorY)
            if (!primaryDragged && totalMoved > 14f) {
                primaryDragged = true
                callback.onTwoFingerDragStart(primaryDownCursorX, primaryDownCursorY)
            }
            if (primaryDragged) {
                callback.onTwoFingerDragMove(prevX, prevY, cursorX, cursorY)
            }
        }
    }

    private fun handleTwoFingerScroll(event: MotionEvent, cfg: TuyaConfig, nowMs: Long) {
        val v = event.getAxisValue(MotionEvent.AXIS_VSCROLL)
        val h = event.getAxisValue(MotionEvent.AXIS_HSCROLL)

        // 按自然/传统滚动方向换算成触屏滑动位移（正数 = 向下/向右滑）
        if (abs(v) > 0.01f) {
            val vDir = if (cfg.verticalNaturalScroll) 1f else -1f
            accumScrollV += v * 190f * vDir
        }
        if (abs(h) > 0.01f) {
            val hDir = if (cfg.horizontalNaturalScroll) 1f else -1f
            accumScrollH += h * 190f * hDir
        }

        // 每 95ms 或位移累积满 120px 触发一次平滑的中央安全区触屏滑动，避免高频相互打断
        val elapsed = nowMs - lastScrollDispatchMs
        val absV = abs(accumScrollV)
        val absH = abs(accumScrollH)
        if (elapsed >= 95L || absV >= 140f || absH >= 140f) {
            if (absV >= absH && absV >= 28f) {
                val dy = accumScrollV.coerceIn(-460f, 460f)
                accumScrollV = 0f
                accumScrollH = 0f
                lastScrollDispatchMs = nowMs
                callback.onVerticalScrollInject(cursorX, cursorY, dy, 0f)
            } else if (absH > absV && absH >= 28f) {
                val dx = accumScrollH.coerceIn(-460f, 460f)
                accumScrollV = 0f
                accumScrollH = 0f
                lastScrollDispatchMs = nowMs
                callback.onHorizontalScrollInject(cursorX, cursorY, dx, 0f)
            }
        }
    }

    private fun handleButtonPress(event: MotionEvent, nowMs: Long) {
        when (event.actionButton) {
            MotionEvent.BUTTON_SECONDARY -> {
                // 双指轻点 → 触屏单指长按
                callback.onLongPressInject(cursorX, cursorY)
            }
            MotionEvent.BUTTON_PRIMARY -> {
                primaryPressed = true
                primaryDragged = false
                primaryDownMs = nowMs
                primaryDownCursorX = cursorX
                primaryDownCursorY = cursorY
            }
        }
    }

    private fun handleButtonRelease(event: MotionEvent, nowMs: Long) {
        if (event.actionButton != MotionEvent.BUTTON_PRIMARY) return
        primaryPressed = false
        if (primaryDragged) {
            primaryDragged = false
            callback.onTwoFingerDragEnd(cursorX, cursorY)
            return
        }
        // 单指轻点两下 → 触屏单指轻点
        if (nowMs - primaryDownMs < 240L) {
            if (nowMs - lastPrimaryUpMs <= DOUBLE_TAP_WINDOW_MS) {
                lastPrimaryUpMs = 0L
                callback.onSingleTapInject(cursorX, cursorY)
            } else {
                lastPrimaryUpMs = nowMs
            }
        }
    }
}
