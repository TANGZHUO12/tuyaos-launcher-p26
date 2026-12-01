package com.tuyaos.launcher.data

import android.app.usage.UsageStatsManager
import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

data class TombstoneEntry(
    val packageName: String,
    val lastActiveTimeMs: Long,
    val isRecentWarm: Boolean // true = 5分钟内活跃(绿点), false = 后台墓碑休眠态(灰/琥珀点)
)

/**
 * 右侧墓碑栏（后台应用）仓库：
 * 无数量上限，融合：
 * 1. 涂鸦OS 启动会话记录（不依赖任何特殊权限即可工作）
 * 2. Android UsageStatsManager 近期使用记录（授予“使用情况访问权限”后自动补全所有后台应用）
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
        rebuildFromMerged(emptyMap())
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
        val usageMap = queryUsageRecent(installedPackages)
        rebuildFromMerged(usageMap)
    }

    private fun queryUsageRecent(installedPackages: Set<String>): Map<String, Long> {
        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
            ?: return emptyMap()
        val now = System.currentTimeMillis()
        val start = now - 24L * 60L * 60L * 1000L // 最近 24 小时
        val stats = runCatching {
            usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, start, now)
        }.getOrNull().orEmpty()

        val result = mutableMapOf<String, Long>()
        for (s in stats) {
            val pkg = s.packageName ?: continue
            if (pkg == context.packageName) continue
            if (pkg in dismissedPackages) continue
            if (installedPackages.isNotEmpty() && pkg !in installedPackages) continue
            if (s.lastTimeUsed > 0L) {
                val prev = result[pkg] ?: 0L
                if (s.lastTimeUsed > prev) result[pkg] = s.lastTimeUsed
            }
        }
        return result
    }

    private fun rebuildFromMerged(usageMap: Map<String, Long>) {
        val now = System.currentTimeMillis()
        val merged = mutableMapOf<String, Long>()
        usageMap.forEach { (k, v) -> merged[k] = v }
        sessionTimestamps.forEach { (k, v) ->
            val prev = merged[k] ?: 0L
            if (v > prev) merged[k] = v
        }
        val sorted = merged.entries
            .filter { it.key !in dismissedPackages }
            .sortedByDescending { it.value }
            .map { (pkg, ts) ->
                TombstoneEntry(
                    packageName = pkg,
                    lastActiveTimeMs = ts,
                    isRecentWarm = (now - ts) <= 5L * 60L * 1000L
                )
            }
        _entries.value = sorted
    }
}
