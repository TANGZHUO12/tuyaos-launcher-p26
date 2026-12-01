package com.tuyaos.launcher.input

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot

/**
 * 1€ (One-Euro) 自适应低延迟滤波器：
 * 慢速移动时强平滑消除手指微抖，快速甩动时自动放宽截止频率实现零滞后跟手。
 */
class OneEuroFilter(
    private val minCutoff: Float = 1.8f,
    private val beta: Float = 0.045f,
    private val dCutoff: Float = 1.0f
) {
    private var lastTimeNs: Long = 0L
    private var prevValue: Float = 0f
    private var prevDeriv: Float = 0f
    private var initialized = false

    fun reset() {
        initialized = false
        lastTimeNs = 0L
        prevValue = 0f
        prevDeriv = 0f
    }

    fun filter(value: Float, timestampNs: Long): Float {
        if (!initialized) {
            initialized = true
            lastTimeNs = timestampNs
            prevValue = value
            prevDeriv = 0f
            return value
        }
        val dt = ((timestampNs - lastTimeNs) / 1_000_000_000f).coerceIn(0.002f, 0.08f)
        lastTimeNs = timestampNs

        val rawDeriv = (value - prevValue) / dt
        val aD = alpha(dCutoff, dt)
        val filteredDeriv = aD * rawDeriv + (1f - aD) * prevDeriv
        prevDeriv = filteredDeriv

        val cutoff = minCutoff + beta * abs(filteredDeriv)
        val a = alpha(cutoff, dt)
        val result = a * value + (1f - a) * prevValue
        prevValue = result
        return result
    }

    private fun alpha(cutoff: Float, dt: Float): Float {
        val tau = 1f / (2f * PI.toFloat() * cutoff)
        return 1f / (1f + tau / dt)
    }
}

/**
 * macOS 风格非线性指针加速曲线：
 * - 极慢微调 (speed < 0.35)：0.48x 增益，轻松精准点中极小文字/图标
 * - 常规移动 (0.35..1.8)：平滑 Sigmoid 过渡至 1.1x~1.6x
 * - 快速甩动 (> 1.8)：最高 2.65x，单次轻甩横跨 1440px 全屏
 */
object ApplePointerCurve {
    fun apply(
        dxPx: Float,
        dyPx: Float,
        dtSec: Float,
        userSpeedMultiplier: Float
    ): Pair<Float, Float> {
        val safeDt = dtSec.coerceIn(0.004f, 0.06f)
        val dist = hypot(dxPx, dyPx)
        if (dist < 0.01f) return 0f to 0f

        // 归一化速度 (dp/s 量级换算)
        val velocity = (dist / safeDt) / 900f
        // 平滑 Sigmoid 加速倍率: [0.48, 2.65]
        val sigmoid = 1f / (1f + exp(-2.4f * (velocity - 0.95f)))
        val gain = (0.48f + 2.17f * sigmoid) * userSpeedMultiplier.coerceIn(0.35f, 2.6f)

        return (dxPx * gain) to (dyPx * gain)
    }
}
