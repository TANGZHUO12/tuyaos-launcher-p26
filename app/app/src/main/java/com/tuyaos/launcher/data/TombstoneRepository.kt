package com.tuyaos.launcher.data

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

data class TombstoneEntry(
    val packageName: String,
    /** 最近一次访问的时间戳（毫秒），按此倒序排列 */
    val lastActiveTimeMs: Long
)

/**
 * 右侧「最近访问」栏仓库：
 * 无数量上限，按最近访问时间倒序排列，实时同步你刚打开/使用过的应用（排除涂鸦OS自身）。
 *
 * 数据源融合：
 * 1. UsageStatsManager.queryUsageStats（最近 7 天）：授予「使用情况访问权限」后立即显示近期用过的应用
 * 2. UsageStatsManager.queryEvents（最近 2 小时）：毫秒级捕捉刚切换过的应用，立刻顶到最前
 * 3. 涂鸦OS 自身启动记录（recordLaunch）：即使未开权限，从涂鸦OS 启动的应用也能即时出现
 */
class TombstoneRepository(private val context: Context) {

    private companion object {
        const val STATS_LOOKBACK_MS = 7L * 24L * 60L * 60L * 1000L
        const val EVENTS_LOOKBACK_MS = 2L * 60L * 60L * 1000L
    }

    private val _entries = MutableStateFlow<List<TombstoneEntry>>(emptyList())
    val entries: StateFlow<List<TombstoneEntry>> = _entries.asStateFlow()

    /** 本次会话中涂鸦OS 自己启动的应用时间 */
    private val sessionLaunches = LinkedHashMap<String, Long>()

    /** 手动移除时间点：若应用在该时间之后有新的访问，会重新出现 */
    private val dismissedAtMs = HashMap<String, Long>()

    fun recordLaunch(packageName: String) {
        if (packageName == context.packageName) return
        val now = System.currentTimeMillis()
        dismissedAtMs.remove(packageName)
        sessionLaunches[packageName] = now
        val current = _entries.value.filterNot { it.packageName == packageName }
        _entries.value = listOf(TombstoneEntry(packageName, now)) + current
    }

    fun dismiss(packageName: String) {
        val now = System.currentTimeMillis()
        dismissedAtMs[packageName] = now
        sessionLaunches.remove(packageName)
        _entries.value = _entries.value.filterNot { it.packageName == packageName }
    }

    fun clearAll() {
        val now = System.currentTimeMillis()
        _entries.value.forEach { dismissedAtMs[it.packageName] = now }
        sessionLaunches.clear()
        _entries.value = emptyList()
    }

    suspend fun refresh(installedPackages: Set<String> = emptySet()) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val merged = HashMap<String, Long>()

        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
        if (usm != null) {
            // 1. 近期汇总统计（覆盖过去 7 天）
            runCatching {
                val stats = usm.queryUsageStats(
                    UsageStatsManager.INTERVAL_DAILY,
                    now - STATS_LOOKBACK_MS,
                    now
                )
                for (s in stats.orEmpty()) {
                    val pkg = s.packageName ?: continue
                    val ts = s.lastTimeUsed
                    if (ts <= 0L) continue
                    val prev = merged[pkg] ?: 0L
                    if (ts > prev) merged[pkg] = ts
                }
            }

            // 2. 近期实时事件流（毫秒级最新访问，立即置顶）
            @Suppress("DEPRECATION")
            runCatching {
                val events = usm.queryEvents(now - EVENTS_LOOKBACK_MS, now)
                val ev = UsageEvents.Event()
                while (events.hasNextEvent()) {
                    events.getNextEvent(ev)
                    val pkg = ev.packageName ?: continue
                    if (ev.eventType == UsageEvents.Event.ACTIVITY_RESUMED ||
                        ev.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND
                    ) {
                        val prev = merged[pkg] ?: 0L
                        if (ev.timeStamp > prev) merged[pkg] = ev.timeStamp
                    }
                }
            }
        }

        // 3. 合并涂鸦OS 自身启动记录
        sessionLaunches.forEach { (pkg, ts) ->
            val prev = merged[pkg] ?: 0L
            if (ts > prev) merged[pkg] = ts
        }

        val list = merged.entries
            .asSequence()
            .filter { (pkg, ts) ->
                if (pkg == context.packageName) return@filter false
                if (installedPackages.isNotEmpty() && pkg !in installedPackages) return@filter false
                val dismissedTs = dismissedAtMs[pkg]
                if (dismissedTs != null && ts <= dismissedTs) return@filter false
                true
            }
            .sortedByDescending { it.value }
            .map { (pkg, ts) -> TombstoneEntry(packageName = pkg, lastActiveTimeMs = ts) }
            .toList()

        _entries.value = list
    }
}
