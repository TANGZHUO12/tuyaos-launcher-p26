package com.tuyaos.launcher.data

import android.content.Context
import android.os.Environment
import android.os.storage.StorageManager
import android.os.storage.StorageVolume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File

/** 一个已挂载的可移动存储卷（U 盘 / 读卡器） */
data class UsbDriveInfo(
    val id: String,          // 挂载根路径，全局唯一
    val path: String,        // 例如 /storage/1234-5678
    val description: String, // 系统给的卷描述（品牌名等）
    val label: String,       // 桌面上显示的名字
    val readable: Boolean    // 当前权限下能否直接读取内容
)

/**
 * U 盘即插即用仓库：
 * - 通过 StorageManager 枚举「非主存储 + 已挂载」的卷；拿不到目录时再用各卷上的应用专属目录反推挂载点
 * - 插入 → [drives] 里出现 → 桌面第一格显示 U 盘；拔出 → 消失
 * - 桌面停留时轮询 + 监听系统挂载广播，保证拔插后 1~2 秒内同步
 */
class UsbDriveRepository(private val context: Context) {

    private val _drives = MutableStateFlow<List<UsbDriveInfo>>(emptyList())
    val drives: StateFlow<List<UsbDriveInfo>> = _drives.asStateFlow()

    suspend fun refresh() = withContext(Dispatchers.IO) {
        val found = LinkedHashMap<String, String>() // 挂载根路径 -> 卷描述

        val sm = context.getSystemService(Context.STORAGE_SERVICE) as? StorageManager
        val volumes = runCatching { sm?.storageVolumes.orEmpty() }.getOrDefault(emptyList())
        val primaryPath = Environment.getExternalStorageDirectory().absolutePath
        for (vol in volumes) {
            if (vol.isPrimary || !isMounted(vol)) continue
            val dirPath = runCatching { vol.directory?.absolutePath }.getOrNull()
                ?: vol.uuid?.let { uuid -> "/storage/$uuid" }
                ?: continue
            if (File(dirPath).isDirectory && dirPath != primaryPath) {
                found[dirPath] = vol.getDescription(context)
            }
        }

        // 兜底：部分 ROM 不给 directory，但 getExternalFilesDirs 会列出每个共享卷上的应用目录
        runCatching { context.getExternalFilesDirs(null) }.getOrNull()?.filterNotNull()?.forEach { appDir ->
            val cut = appDir.absolutePath.indexOf("/Android/")
            if (cut <= 0) return@forEach
            val root = appDir.absolutePath.substring(0, cut)
            if (root != primaryPath && root !in found && File(root).isDirectory) {
                found[root] = "USB"
            }
        }

        val list = found.entries.mapIndexedNotNull { index, (path, description) ->
            val root = File(path)
            val canList = runCatching { root.canRead() && root.list() != null }.getOrDefault(false)
            UsbDriveInfo(
                id = path,
                path = path,
                description = description,
                label = if (found.size <= 1) "U盘" else "U盘${index + 1}",
                readable = canList
            )
        }
        val previous = _drives.value.map { it.id }.toSet()
        _drives.value = list
        // 返回值给调用方判断是否发生过插拔
        return@withContext (previous != list.map { it.id }.toSet())
    }

    // getState() 在 API 34 标记弃用但仍可用（getMediaState() 不是公开 API）
    @Suppress("DEPRECATION")
    private fun isMounted(vol: StorageVolume): Boolean {
        val state = vol.state
        return state == Environment.MEDIA_MOUNTED || state == Environment.MEDIA_MOUNTED_READ_ONLY
    }

    companion object {
        /** 这条路径是否位于某个 U 盘卷上 */
        fun isOnDrive(path: String, drives: List<UsbDriveInfo>): Boolean =
            drives.any { path == it.path || path.startsWith(it.path + "/") }
    }
}
