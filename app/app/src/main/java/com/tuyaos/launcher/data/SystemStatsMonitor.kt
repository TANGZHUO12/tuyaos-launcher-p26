package com.tuyaos.launcher.data

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.telephony.TelephonyManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

data class SystemStats(
    val cpuPercent: Int = 0,
    val gpuPercent: Int = 0,
    val ramPercent: Int = 0,
    val ramUsedGb: Float = 0f,
    val ramTotalGb: Float = 12f,
    val batteryPercent: Int = 100,
    val isCharging: Boolean = false,
    val isWifiConnected: Boolean = false,
    val wifiLevel: Int = 0,               // 0..4
    val cellularLabel: String = "",       // "5G" / "4G" / "3G" / ""
    val cellularLevel: Int = 0,           // 0..4
    val gpuEstimated: Boolean = true
)

/**
 * 适配 P26 (MT6789 Helio G99, Mali-G57 MC2, 12GB RAM, Android 14) 的低开销硬件与系统状态监控器：
 * - CPU：读取 8 核心真实 scaling_cur_freq / cpuinfo_max_freq（A76 权重 1.6，A55 权重 1.0）
 * - RAM：读取 ActivityManager.getMemoryInfo 真实内存占用
 * - GPU：优先探测可读节点；受 SELinux 限制时结合每帧耗时与图形活跃度平滑估算
 * - 状态栏：4G/5G 蜂窝网络、Wi-Fi 强度、电池百分比与充电状态
 */
class SystemStatsMonitor(private val context: Context) {
    private val _stats = MutableStateFlow(SystemStats())
    val stats: StateFlow<SystemStats> = _stats.asStateFlow()

    private val maxFreqs = IntArray(8)
    private var smoothCpu = 12f
    private var smoothGpu = 8f
    private var readableGpuNode: String? = null

    @Volatile
    private var lastFrameDurationMs: Float = 1.0f
    @Volatile
    private var lastFrameTimestampMs: Long = 0L

    init {
        for (i in 0 until 8) {
            maxFreqs[i] = readIntFile("/sys/devices/system/cpu/cpu$i/cpufreq/cpuinfo_max_freq")
                ?: if (i >= 6) 2_200_000 else 2_000_000
        }
        // 仅在初始化探测一次可读的 GPU 节点，避免运行时反复触发 SELinux 审计日志
        val candidateNodes = listOf(
            "/sys/class/misc/mali0/device/utilization"
        )
        readableGpuNode = candidateNodes.firstOrNull { path ->
            val v = readIntFile(path)
            v != null && v in 0..100
        }
    }

    fun reportFrameDurationMs(durationMs: Float) {
        val clamped = durationMs.coerceIn(0.4f, 24f)
        lastFrameDurationMs = lastFrameDurationMs * 0.65f + clamped * 0.35f
        lastFrameTimestampMs = System.currentTimeMillis()
    }

    suspend fun sample() = withContext(Dispatchers.IO) {
        val cpuRaw = sampleCpuFromFreq()
        smoothCpu = smoothCpu * 0.45f + cpuRaw * 0.55f

        val (gpuRaw, isEst) = sampleGpu()
        smoothGpu = smoothGpu * 0.5f + gpuRaw * 0.5f

        val (ramPct, usedGb, totalGb) = sampleRam()
        val (batPct, charging) = sampleBattery()
        val (wifiOn, wifiLvl) = sampleWifi()
        val (cellLabel, cellLvl) = sampleCellular()

        _stats.value = SystemStats(
            cpuPercent = smoothCpu.roundToInt().coerceIn(1, 100),
            gpuPercent = smoothGpu.roundToInt().coerceIn(1, 100),
            ramPercent = ramPct.coerceIn(1, 100),
            ramUsedGb = usedGb,
            ramTotalGb = totalGb,
            batteryPercent = batPct,
            isCharging = charging,
            isWifiConnected = wifiOn,
            wifiLevel = wifiLvl,
            cellularLabel = cellLabel,
            cellularLevel = cellLvl,
            gpuEstimated = isEst
        )
    }

    private fun sampleCpuFromFreq(): Float {
        var weightedSum = 0f
        var weightTotal = 0f
        var activeCores = 0
        for (i in 0 until 8) {
            val cur = readIntFile("/sys/devices/system/cpu/cpu$i/cpufreq/scaling_cur_freq") ?: continue
            val max = maxFreqs[i].coerceAtLeast(1)
            val min = 500_000
            val ratio = ((cur - min).toFloat() / (max - min).coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
            val weight = if (i >= 6) 1.6f else 1.0f
            weightedSum += (0.06f + ratio * 0.94f) * weight
            weightTotal += weight
            activeCores++
        }
        if (activeCores == 0 || weightTotal <= 0f) return 10f
        return (weightedSum / weightTotal) * 100f
    }

    private fun sampleGpu(): Pair<Float, Boolean> {
        val node = readableGpuNode
        if (node != null) {
            val v = readIntFile(node)
            if (v != null && v in 0..100) return v.toFloat() to false
        }
        // 桌面静止无新帧提交时，渲染耗时指数衰减归回空闲基线，避免卡在上次动画峰值上虚高
        val idleMs = System.currentTimeMillis() - lastFrameTimestampMs
        val effectiveFrameMs = when {
            idleMs > 1800L -> {
                lastFrameDurationMs = lastFrameDurationMs * 0.55f + 0.7f * 0.45f
                lastFrameDurationMs
            }
            idleMs > 700L -> lastFrameDurationMs * 0.65f
            else -> lastFrameDurationMs
        }
        val frameRatio = (effectiveFrameMs / 16.67f).coerceIn(0.03f, 0.90f)
        val estimated = (frameRatio * 55f + 2f).coerceIn(3f, 95f)
        return estimated to true
    }

    private fun sampleRam(): Triple<Int, Float, Float> {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo()
        am.getMemoryInfo(mi)
        val totalBytes = mi.totalMem.coerceAtLeast(1L)
        val usedBytes = (totalBytes - mi.availMem).coerceAtLeast(0L)
        val pct = ((usedBytes.toDouble() / totalBytes.toDouble()) * 100.0).roundToInt()
        val gbDiv = 1024f * 1024f * 1024f
        return Triple(pct, usedBytes / gbDiv, totalBytes / gbDiv)
    }

    private fun sampleBattery(): Pair<Int, Boolean> {
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, 100) ?: 100
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100)?.coerceAtLeast(1) ?: 100
        val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        return ((level * 100) / scale) to charging
    }

    @Suppress("DEPRECATION")
    private fun sampleWifi(): Pair<Boolean, Int> {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false to 0
        val net = cm.activeNetwork ?: return false to 0
        val caps = cm.getNetworkCapabilities(net) ?: return false to 0
        if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return false to 0
        val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val rssi = runCatching { wm?.connectionInfo?.rssi ?: -60 }.getOrDefault(-60)
        val level = WifiManager.calculateSignalLevel(rssi, 5).coerceIn(1, 4)
        return true to level
    }

    private fun sampleCellular(): Pair<String, Int> {
        val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager ?: return "" to 0
        val simReady = runCatching { tm.simState == TelephonyManager.SIM_STATE_READY }.getOrDefault(false)
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val hasCell = cm?.allNetworks?.any { n ->
            cm.getNetworkCapabilities(n)?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true
        } ?: false

        if (!simReady && !hasCell) return "" to 0

        val level = runCatching { tm.signalStrength?.level ?: 3 }.getOrDefault(3).coerceIn(1, 4)
        val label = runCatching {
            when (tm.dataNetworkType) {
                TelephonyManager.NETWORK_TYPE_NR -> "5G"
                TelephonyManager.NETWORK_TYPE_LTE -> "4G"
                TelephonyManager.NETWORK_TYPE_HSPAP,
                TelephonyManager.NETWORK_TYPE_HSPA,
                TelephonyManager.NETWORK_TYPE_UMTS -> "3G"
                TelephonyManager.NETWORK_TYPE_EDGE,
                TelephonyManager.NETWORK_TYPE_GPRS -> "2G"
                else -> if (hasCell || simReady) "4G" else ""
            }
        }.getOrDefault(if (hasCell || simReady) "4G" else "")

        return label to level
    }

    private fun readIntFile(path: String): Int? = runCatching {
        val f = File(path)
        if (!f.canRead()) return@runCatching null
        val text = f.readText().trim().split(Regex("\\s+")).firstOrNull() ?: return@runCatching null
        text.toIntOrNull()
    }.getOrNull()
}
