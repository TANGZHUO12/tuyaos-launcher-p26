package com.tuyaos.launcher.data

import android.app.ActivityManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Build
import android.os.Process
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

data class TombstoneEntry(
    val packageName: String,
    val lastActiveTimeMs: Long,
    /** true = 进程仍存活且处于后台（真墓碑）；false = 有后台记录但进程已被系统回收 */
    val isProcessAlive: Boolean
)

/**
 * 右侧墓碑栏（真实后台）。
 *
 * "墓碑" = 用户打开过、当前被切到后台、且进程仍然存活的 App。
 *
 * 数据来源（交叉验证，缺一不可）：
 *  1. UsageEvents 事件流：回放 ACTIVITY_RESUMED / PAUSED / MOVE_TO_FOREGROUND / BACKGROUND，
 *     算出每个 App 此刻是"前台"还是"后台"。只看状态，不看"最近用过"——昨天用过的 App 不算墓碑。
 *  2. ActivityManager.getRunningAppProcesses()：哪些 App 的进程还活着。
 *  3. 前台 App 不显示（它不是后台）。
 *
 * 没有"使用情况访问权限"时退化为只用进程列表 + 涂鸦OS 自己的启动记录。
 */
class TombstoneRepository(private val context: Context) {
    private val dismissedPackages = mutableSetOf<String>()
    private val sessionTimestamps = linkedMapOf<String, Long>()

    private val _entries = MutableStateFlow<List<TombstoneEntry>>(emptyList())
    val entries: StateFlow<List<TombstoneEntry>> = _entries.asStateFlow()

    fun recordLaunch(packageName: String) {
        if (packageName == context.packageName) return
        dismissedPackages.remove(packageName)
        sessionTimestamps[packageName] = System.currentTimeMillis()
    }

    fun dismiss(packageName: String) {
        dismissedPackages.add(packageName)
        sessionTimestamps.remove(packageName)
        _entries.value = _entries.value.filterNot { it.packageName == packageName }
    }

    fun clearAll() {
        sessionTimestamps.clear()
        _entries.value.forEach { dismissedPackages.add(it.packageName) }
        _entries.value = emptyList()
    }

    suspend fun refresh(installedPackages: Set<String>) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager

        // ---- 1. 进程列表：哪些包名的进程还活着 ----
        val alivePackages = runCatching {
            am.runningAppProcesses
                ?.asSequence()
                ?.filter { proc -> proc.pid != Process.myPid() }
                ?.flatMap { proc -> proc.pkgList?.asSequence().orEmpty() }
                ?.toMutableSet()
        }.getOrNull() ?: mutableSetOf()

        // ---- 2. 事件流：回放最近 30 分钟，算出每个 App 当前的前后台状态 ----
        val state = replayForegroundState(now - LOOKBACK_MS, now)

        // ---- 3. 组装 ----
        val result = mutableListOf<TombstoneEntry>()
        val seen = HashSet<String>()

        // 3a. 有"被切到后台"记录的 App
        for ((pkg, info) in state) {
            if (pkg == context.packageName || pkg in dismissedPackages || pkg in seen) continue
            if (installedPackages.isNotEmpty() && pkg !in installedPackages) continue
            if (!info.isBackground) continue          // 还在前台的不算墓碑
            val alive = pkg in alivePackages
            // 进程已死的保留但标灰：用户刚划掉一个 App，再回来它还在列表里，符合直觉
            result += TombstoneEntry(pkg, info.lastResumedMs, alive)
            seen += pkg
        }

        // 3b. 进程活着但事件流里没有它的（权限没开 / 超出回放窗口 / 没有启动记录）
        //     用涂鸦OS 自己的启动记录补时间戳，没有就当作刚出现
        if (state.isEmpty()) {
            for (pkg in alivePackages) {
                if (pkg == context.packageName || pkg in dismissedPackages || pkg in seen) continue
                if (installedPackages.isNotEmpty() && pkg !in installedPackages) continue
                // 没有权限时只能靠进程列表。系统进程（android / systemui 等）不在 installedPackages 里，自动过滤
                result += TombstoneEntry(pkg, sessionTimestamps[pkg] ?: 0L, true)
                seen += pkg
            }
        }

        // 按最近一次回到后台的时间倒序
        _entries.value = result.sortedByDescending { it.lastActiveTimeMs }
    }

    // ---------------------------------------------------------------------

    private class ForegroundInfo(
        var isBackground: Boolean = false,
        var lastResumedMs: Long = 0L,
        var lastPausedMs: Long = 0L
    )

    /**
     * 回放 UsageEvents，返回每个包名当前是否处于后台。
     * 一个 App 被打开 → resumed；切走 → paused。如果最后一次事件是 paused，它就在后台。
     */
    private fun replayForegroundState(startTime: Long, endTime: Long): Map<String, ForegroundInfo> {
        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
            ?: return emptyMap()
        val map = HashMap<String, ForegroundInfo>()

        runCatching {
            val events: UsageEvents = usm.queryEvents(startTime, endTime)
            val ev = UsageEvents.Event()
            while (events.hasNextEvent()) {
                events.getNextEvent(ev)
                val pkg = ev.packageName ?: continue
                if (pkg == context.packageName) continue
                val info = map.getOrPut(pkg) { ForegroundInfo() }
                when (ev.eventType) {
                    UsageEvents.Event.ACTIVITY_RESUMED,
                    UsageEvents.Event.MOVE_TO_FOREGROUND -> {
                        info.isBackground = false
                        info.lastResumedMs = ev.timeStamp
                    }
                    UsageEvents.Event.ACTIVITY_PAUSED,
                    UsageEvents.Event.MOVE_TO_BACKGROUND -> {
                        info.isBackground = true
                        info.lastPausedMs = ev.timeStamp
                    }
                }
            }
        }
        return map
    }

    companion object {
        private const val LOOKBACK_MS = 30L * 60L * 1000L
    }
}
