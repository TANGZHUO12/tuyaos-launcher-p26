package com.tuyaos.launcher.input

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import com.tuyaos.launcher.R

/**
 * 全局时尚涂鸦手绘箭头光标层：
 * - 运行于 TYPE_ACCESSIBILITY_OVERLAY，跨桌面与全部全屏第三方 App 一致显示
 * - FLAG_NOT_TOUCHABLE | FLAG_NOT_FOCUSABLE，绝不遮挡主屏幕真实手指触摸
 * - 支持涂鸦光标 A / B 实时切换，尺寸灵巧 22dp，尖端对齐 (0,0)
 * - 无任何弹窗/跟随提示文字，干净纯粹
 */
class CursorOverlayController(private val context: Context) {
    private val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private var cursorView: GraffitiCursorView? = null
    private var attached = false

    private val autoFadeRunnable = Runnable {
        cursorView?.animate()?.alpha(0.60f)?.setDuration(420)?.start()
    }

    fun attach() {
        mainHandler.post {
            if (attached) return@post
            val view = GraffitiCursorView(context)
            val lp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
            }
            runCatching {
                wm.addView(view, lp)
                cursorView = view
                attached = true
                val dm = context.resources.displayMetrics
                val initX = dm.widthPixels * 0.5f
                val initY = dm.heightPixels * 0.45f
                view.setCursorPos(initX, initY)
                CursorStateBus.publish(initX, initY, true)
            }
        }
    }

    fun detach() {
        mainHandler.post {
            mainHandler.removeCallbacks(autoFadeRunnable)
            if (attached && cursorView != null) {
                runCatching { wm.removeViewImmediate(cursorView) }
            }
            cursorView = null
            attached = false
        }
    }

    fun setVisible(visible: Boolean) {
        mainHandler.post {
            cursorView?.visibility = if (visible) View.VISIBLE else View.GONE
        }
    }

    fun setCursorStyle(style: String) {
        mainHandler.post {
            cursorView?.setStyle(style)
        }
    }

    fun updatePosition(x: Float, y: Float) {
        mainHandler.post {
            val v = cursorView ?: return@post
            if (v.visibility != View.VISIBLE) v.visibility = View.VISIBLE
            v.animate().cancel()
            v.alpha = 1f
            v.setCursorPos(x, y)
            mainHandler.removeCallbacks(autoFadeRunnable)
            mainHandler.postDelayed(autoFadeRunnable, 5000L)
        }
    }

    /** 点击/长按/缩放时的墨圈水波纹反馈（纯视觉，无文字） */
    fun showRipple(colorArgb: Int) {
        mainHandler.post {
            cursorView?.triggerRipple(colorArgb)
        }
    }

    private class GraffitiCursorView(context: Context) : View(context) {
        private val density = context.resources.displayMetrics.density
        private val cursorSizePx = (22f * density).toInt()
        private val cursorBitmapA: Bitmap = loadScaled(context, R.drawable.ic_tuya_cursor_a)
        private val cursorBitmapB: Bitmap = loadScaled(context, R.drawable.ic_tuya_cursor_b)
        private var activeBitmap: Bitmap = cursorBitmapB
        private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        // 水波纹：从光标尖端向外扩散的描边圆，约 380ms 淡出
        private val ripplePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.4f * density
        }
        private var rippleProgress = 1f
        private var rippleColor = 0xFF3B74A8.toInt()
        private val rippleStep = object : Runnable {
            override fun run() {
                rippleProgress += 0.085f
                if (rippleProgress < 1f) {
                    invalidate()
                    postOnAnimation(this)
                } else {
                    rippleProgress = 1f
                    invalidate()
                }
            }
        }

        fun triggerRipple(color: Int) {
            rippleColor = color
            rippleProgress = 0f
            removeCallbacks(rippleStep)
            postOnAnimation(rippleStep)
        }

        private var cx = 720f
        private var cy = 648f

        private fun loadScaled(ctx: Context, resId: Int): Bitmap {
            val raw = BitmapFactory.decodeResource(ctx.resources, resId)
            return Bitmap.createScaledBitmap(raw, cursorSizePx, cursorSizePx, true)
        }

        fun setStyle(style: String) {
            activeBitmap = if (style == "graffiti_a") cursorBitmapA else cursorBitmapB
            invalidate()
        }

        fun setCursorPos(x: Float, y: Float) {
            cx = x
            cy = y
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            // 防止光标尖端卡在屏幕最右/最底边缘导致图标完全不可见，至少保留 8px 可见
            val maxDrawX = (width - 8f).coerceAtLeast(0f)
            val maxDrawY = (height - 8f).coerceAtLeast(0f)
            val drawX = cx.coerceIn(0f, maxDrawX)
            val drawY = cy.coerceIn(0f, maxDrawY)

            // 水波纹在光标下面画
            if (rippleProgress < 1f) {
                val radius = (10f + 30f * rippleProgress) * density
                val alpha = ((1f - rippleProgress) * 200f).toInt().coerceIn(0, 255)
                ripplePaint.color = (rippleColor and 0x00FFFFFF) or (alpha shl 24)
                canvas.drawCircle(drawX, drawY, radius, ripplePaint)
            }

            canvas.drawBitmap(activeBitmap, drawX, drawY, bitmapPaint)
        }
    }
}
