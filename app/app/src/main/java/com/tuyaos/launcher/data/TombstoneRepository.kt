package com.tuyaos.launcher.data

import android.app.ActivityManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Process
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

data class TombstoneEntry(
    val packageName: String,
    val processName: String,
    val pid: Int
)

/**
 * 右侧墓碑栏 = 系统后台。
 *
 * 系统当前有哪些应用进程活着，墓碑栏就显示哪些，只排除涂鸦OS 自己。
 * 不做时间窗口、不判断"是否切到后台"、不看使用记录。
 *
 * 过滤掉的只有两类：
 *  - 涂鸦OS 自己
 *  - 没有启动入口的纯系统进程（没有图标，点了也没法打开）
 */
class TombstoneRepository(private val context: Context) {

    private val _entries = MutableStateFlow<List<TombstoneEntry>>(emptyList())
    val entries: StateFlow<List<TombstoneEntry>> = _entries.asStateFlow()

    /** 把某个包从墓碑栏隐藏，直到它的进程重新出现（pid 变化） */
    private val hiddenUntilPidChange = HashMap<String, Int>()

    suspend fun refresh() = withContext(Dispatchers.IO) {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val pm = context.packageManager

        val processes = runCatching { am.runningAppProcesses }.getOrNull().orEmpty()

        val seen = HashSet<String>()
        val result = ArrayList<TombstoneEntry>()
        for (proc in processes) {
            if (proc.pid == Process.myPid()) continue
            val pkgs = proc.pkgList ?: continue
            for (pkg in pkgs) {
                if (pkg == context.packageName) continue
                if (!seen.add(pkg)) continue

                // 用户隐藏过，且进程没换过，继续隐藏
                if (hiddenUntilPidChange[pkg] == proc.pid) continue

                // 只显示有启动入口的应用，过滤掉没有图标的系统服务进程
                val hasLauncher = runCatching { pm.getLaunchIntentForPackage(pkg) != null }.getOrDefault(false)
                if (!hasLauncher) continue

                result += TombstoneEntry(packageName = pkg, processName = proc.processName.orEmpty(), pid = proc.pid)
            }
        }

        _entries.value = result.sortedBy { it.packageName }
    }

    fun dismiss(packageName: String) {
        val pid = _entries.value.firstOrNull { it.packageName == packageName }?.pid ?: return
        hiddenUntilPidChange[packageName] = pid
        _entries.value = _entries.value.filterNot { it.packageName == packageName }
    }

    fun clearAll() {
        _entries.value.forEach { hiddenUntilPidChange[it.packageName] = it.pid }
        _entries.value = emptyList()
    }
}
