package com.tuyaos.launcher.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

data class DesktopItem(
    val id: String,
    val name: String,
    val path: String,
    val isDirectory: Boolean,
    val isShortcut: Boolean,
    val sizeBytes: Long,
    val lastModified: Long,
    val extension: String,
    val exists: Boolean = true,
    /** 插入的 U 盘：不是桌面目录里的真实条目，而是挂载卷的入口 */
    val isDrive: Boolean = false,
    val driveReadable: Boolean = true,
    val driveDescription: String = ""
) {
    val kind: FileKind
        get() = if (isDrive || isDirectory) FileKind.FOLDER else FileTypes.kindOfExtension(extension)
}

/**
 * 真实文件桌面仓库。
 *
 * 更新契约（桌面文件绝对不能丢）：
 * 1. 规范桌面目录固定为 /storage/emulated/0/TuyaOS/Desktop（共享存储，卸载应用也不会删），永不改路径。
 * 2. 未授权时回退到应用私有目录；一旦拿到「所有文件访问权限」，[refresh] 会把私有目录里的文件
 *    无损并入规范目录（同一存储卷优先原子 rename，否则 复制 → 校验 → 删除源），并把桌面排序记录一并改过去。
 * 3. 排序记录按条目 id（真实路径）保存，U 盘等动态条目不参与排序，插拔不会打乱已有文件位置。
 */
class DesktopRepository(
    private val context: Context,
    private val settings: TuyaSettings,
    private val usbDrives: UsbDriveRepository
) {
    private val _items = MutableStateFlow<List<DesktopItem>>(emptyList())
    val items: StateFlow<List<DesktopItem>> = _items.asStateFlow()

    /** 当前是否有全盘访问权限（false 时规范桌面目录读不到，UI 提示去授权） */
    private val _hasAllFilesAccess = MutableStateFlow(false)
    val hasAllFilesAccessFlow: StateFlow<Boolean> = _hasAllFilesAccess.asStateFlow()

    /** 本次因拿到权限而从私有目录并入规范目录的文件数，UI 消费后归零 */
    val mergedLegacyCount = MutableStateFlow(0)

    private val canonicalRoot: File = File(Environment.getExternalStorageDirectory(), "TuyaOS/Desktop")

    private val fallbackRoot: File by lazy {
        File(context.getExternalFilesDir(null) ?: context.filesDir, "TuyaOS/Desktop")
    }

    fun hasAllFilesAccess(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else true

    /** 桌面目录：有全盘权限 → 规范目录；否则回退应用私有目录 */
    fun getDesktopRootDir(): File = if (hasAllFilesAccess()) canonicalRoot else fallbackRoot

    /** 桌面目录的规范路径（无论是否已授权），给设置页展示 */
    fun getCanonicalRootDir(): File = canonicalRoot

    suspend fun refresh() = withContext(Dispatchers.IO) {
        val hasAccess = hasAllFilesAccess()
        _hasAllFilesAccess.value = hasAccess
        val root = if (hasAccess) canonicalRoot else fallbackRoot
        if (!root.exists()) runCatching { root.mkdirs() }

        if (hasAccess && fallbackRoot.absolutePath != root.absolutePath) {
            val merged = mergeLegacyDesktop(root)
            if (merged > 0) mergedLegacyCount.value = mergedLegacyCount.value + merged
        }

        val realFiles = listVisible(root).map { file ->
            DesktopItem(
                id = "real:${file.absolutePath}",
                name = file.name,
                path = file.absolutePath,
                isDirectory = file.isDirectory,
                isShortcut = false,
                sizeBytes = if (file.isDirectory) (file.listFiles()?.size?.toLong() ?: 0L) else file.length(),
                lastModified = file.lastModified(),
                extension = if (file.isDirectory) "" else file.extension.lowercase(),
                exists = file.exists()
            )
        }

        val shortcuts = settings.config.value.desktopShortcuts.map { ref ->
            val target = File(ref.targetPath)
            val isDir = if (target.exists()) target.isDirectory else ref.isDirectory
            DesktopItem(
                id = "shortcut:${ref.id}",
                name = ref.name,
                path = ref.targetPath,
                isDirectory = isDir,
                isShortcut = true,
                sizeBytes = if (target.exists()) {
                    if (isDir) (target.listFiles()?.size?.toLong() ?: 0L) else target.length()
                } else 0L,
                lastModified = if (target.exists()) target.lastModified() else 0L,
                extension = if (isDir) "" else target.extension.lowercase(),
                exists = target.exists()
            )
        }

        val drives = usbDrives.drives.value.map { d ->
            DesktopItem(
                id = "drive:${d.id}",
                name = d.label,
                path = d.path,
                isDirectory = true,
                isShortcut = false,
                sizeBytes = 0L,
                lastModified = 0L,
                extension = "",
                isDrive = true,
                driveReadable = d.readable,
                driveDescription = d.description
            )
        }

        val orderMap = settings.config.value.desktopOrder
            .withIndex()
            .associate { (idx, id) -> id to idx }

        val files = (realFiles + shortcuts).sortedWith(
            compareBy<DesktopItem> { orderMap[it.id] ?: Int.MAX_VALUE }
                .thenByDescending { it.isDirectory }
                .thenBy { it.name.lowercase() }
        )

        _items.value = drives + files
    }

    suspend fun createDesktopFolder(name: String): Boolean = withContext(Dispatchers.IO) {
        val clean = name.trim().replace("/", "_")
        if (clean.isEmpty()) return@withContext false
        val target = File(getDesktopRootDir(), clean)
        val ok = if (target.exists()) false else runCatching { target.mkdirs() }.getOrDefault(false)
        if (ok) refresh()
        ok
    }

    /** 直接在桌面目录创建真实 .md 或 .txt 文件并返回该文件（方便立即用浮窗编辑器打开） */
    suspend fun createDesktopTextFile(
        name: String,
        defaultExtension: String = "md",
        initialContent: String = ""
    ): File? = withContext(Dispatchers.IO) {
        val cleanBase = name.trim().replace("/", "_")
        if (cleanBase.isEmpty()) return@withContext null
        val lower = cleanBase.lowercase()
        val finalName = if (lower.endsWith(".md") || lower.endsWith(".txt")) {
            cleanBase
        } else {
            "$cleanBase.$defaultExtension"
        }
        val target = resolveUniqueTarget(getDesktopRootDir(), finalName)
        val ok = runCatching {
            target.writeText(initialContent, Charsets.UTF_8)
            true
        }.getOrDefault(false)
        if (ok) {
            refresh()
            target
        } else null
    }

    /** 将真实文件或整个文件夹直接复制到桌面目录 (/TuyaOS/Desktop) */
    suspend fun copyToDesktop(source: File): File? = withContext(Dispatchers.IO) {
        if (!source.exists()) return@withContext null
        val root = getDesktopRootDir()
        // 避免把桌面目录复制到自身内部
        if (source.canonicalPath == root.canonicalPath ||
            root.canonicalPath.startsWith(source.canonicalPath + File.separator)
        ) {
            return@withContext null
        }
        val dst = resolveUniqueTarget(root, source.name)
        val ok = runCatching {
            if (source.isDirectory) {
                source.copyRecursively(dst, overwrite = false)
            } else {
                source.copyTo(dst, overwrite = false)
                true
            }
        }.getOrDefault(false)
        if (ok) {
            refresh()
            dst
        } else null
    }

    /** 将真实文件或整个文件夹直接移动到桌面目录 (/TuyaOS/Desktop) */
    suspend fun moveToDesktop(source: File): File? = withContext(Dispatchers.IO) {
        if (!source.exists()) return@withContext null
        val root = getDesktopRootDir()
        if (source.parentFile?.canonicalPath == root.canonicalPath) return@withContext source
        if (source.canonicalPath == root.canonicalPath ||
            root.canonicalPath.startsWith(source.canonicalPath + File.separator)
        ) {
            return@withContext null
        }
        val dst = resolveUniqueTarget(root, source.name)
        val ok = runCatching {
            if (source.renameTo(dst)) {
                true
            } else {
                val copied = if (source.isDirectory) {
                    source.copyRecursively(dst, overwrite = false)
                } else {
                    source.copyTo(dst, overwrite = false)
                    true
                }
                if (copied) source.deleteRecursively() else false
            }
        }.getOrDefault(false)
        if (ok) {
            refresh()
            dst
        } else null
    }

    suspend fun addShortcutToDesktop(targetFile: File, customName: String? = null) = withContext(Dispatchers.IO) {
        val path = targetFile.absolutePath
        val existing = settings.config.value.desktopShortcuts
        if (existing.any { it.targetPath == path }) return@withContext
        val ref = DesktopShortcutRef(
            id = UUID.randomUUID().toString().take(8),
            name = customName?.trim()?.takeIf { it.isNotEmpty() } ?: targetFile.name,
            targetPath = path,
            isDirectory = targetFile.isDirectory
        )
        settings.update { it.copy(desktopShortcuts = it.desktopShortcuts + ref) }
        refresh()
    }

    suspend fun renameItem(item: DesktopItem, newName: String): Boolean = withContext(Dispatchers.IO) {
        val clean = newName.trim().replace("/", "_")
        if (clean.isEmpty()) return@withContext false
        if (item.isShortcut) {
            val sid = item.id.removePrefix("shortcut:")
            settings.update { cfg ->
                cfg.copy(desktopShortcuts = cfg.desktopShortcuts.map {
                    if (it.id == sid) it.copy(name = clean) else it
                })
            }
            refresh()
            true
        } else {
            val src = File(item.path)
            val dst = File(src.parentFile ?: getDesktopRootDir(), clean)
            val ok = !dst.exists() && runCatching { src.renameTo(dst) }.getOrDefault(false)
            if (ok) {
                remapOrderId("real:${src.absolutePath}", "real:${dst.absolutePath}", src.absolutePath, dst.absolutePath)
                refresh()
            }
            ok
        }
    }

    suspend fun removeItem(item: DesktopItem, deleteRealFile: Boolean = false): Boolean = withContext(Dispatchers.IO) {
        if (item.isDrive) return@withContext false
        if (item.isShortcut) {
            val sid = item.id.removePrefix("shortcut:")
            settings.update { cfg ->
                cfg.copy(desktopShortcuts = cfg.desktopShortcuts.filterNot { it.id == sid })
            }
            refresh()
            true
        } else if (deleteRealFile) {
            val ok = runCatching { File(item.path).deleteRecursively() }.getOrDefault(false)
            if (ok) {
                settings.update { cfg -> cfg.copy(desktopOrder = cfg.desktopOrder.filterNot { it == item.id }) }
                refresh()
            }
            ok
        } else false
    }

    /** 调整桌面文件顺序（from / to 均为「不含 U 盘」的文件序号） */
    fun moveItemOrder(fromIndex: Int, toIndex: Int) {
        val current = _items.value.filterNot { it.isDrive }.toMutableList()
        if (fromIndex !in current.indices || toIndex !in current.indices || fromIndex == toIndex) return
        val moved = current.removeAt(fromIndex)
        current.add(toIndex, moved)
        _items.value = _items.value.filter { it.isDrive } + current
        settings.update { it.copy(desktopOrder = current.map { item -> item.id }) }
    }

    fun openFileWithSystem(file: File): Boolean {
        if (!file.exists() || file.isDirectory) return false
        return runCatching {
            val uri: Uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )
            val ext = file.extension.lowercase()
            val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "*/*"
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mime)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(Intent.createChooser(intent, "打开 ${file.name}").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        }.getOrDefault(false)
    }

    // =========================================================================
    // 更新迁移：把旧版本落在应用私有目录的桌面文件无损并入规范桌面目录
    // =========================================================================
    private fun mergeLegacyDesktop(target: File): Int {
        val legacy = fallbackRoot
        if (legacy.absolutePath == target.absolutePath) return 0
        val leftovers = runCatching { legacy.listFiles() }
            .getOrNull()
            ?.filter { !it.name.startsWith(".") }
            ?: return 0
        if (leftovers.isEmpty()) return 0

        var merged = 0
        for (src in leftovers) {
            if (!src.exists()) continue
            val dst = resolveUniqueTarget(target, src.name)
            // 同一存储卷上 rename 是原子的；跨卷或不允许 rename 时再走 复制 → 校验 → 删除源
            val ok = runCatching { src.renameTo(dst) }.getOrDefault(false) ||
                (copyVerified(src, dst) && runCatching { src.deleteRecursively() }.getOrDefault(false))
            if (ok) {
                merged++
                remapOrderId("real:${src.absolutePath}", "real:${dst.absolutePath}", src.absolutePath, dst.absolutePath)
            }
        }
        return merged
    }

    private fun copyVerified(src: File, dst: File): Boolean = runCatching {
        if (src.isDirectory) src.copyRecursively(dst, overwrite = false) else src.copyTo(dst, overwrite = false)
        treeFingerprint(src) == treeFingerprint(dst)
    }.getOrDefault(false)

    /** (文件数, 总字节数)，用于校验复制是否完整 */
    private fun treeFingerprint(root: File): Pair<Int, Long> {
        var count = 0
        var bytes = 0L
        root.walkTopDown().forEach { f ->
            if (f.isFile) {
                count++
                bytes += f.length()
            }
        }
        return count to bytes
    }

    /** 文件搬家后，把桌面排序与旧快捷方式里的旧路径一并改成新路径 */
    private fun remapOrderId(oldId: String, newId: String, oldPath: String, newPath: String) {
        settings.update { cfg ->
            val orderHasOld = oldId in cfg.desktopOrder
            val shortcutHasOld = cfg.desktopShortcuts.any { it.targetPath == oldPath }
            if (!orderHasOld && !shortcutHasOld) return@update cfg
            cfg.copy(
                desktopOrder = if (orderHasOld) cfg.desktopOrder.map { if (it == oldId) newId else it } else cfg.desktopOrder,
                desktopShortcuts = cfg.desktopShortcuts.map {
                    if (it.targetPath == oldPath) it.copy(targetPath = newPath) else it
                }
            )
        }
    }

    private fun listVisible(dir: File): List<File> =
        runCatching { dir.listFiles()?.toList().orEmpty() }.getOrDefault(emptyList())
            .filter { !it.name.startsWith(".") }

    private fun resolveUniqueTarget(dir: File, fileName: String): File {
        var candidate = File(dir, fileName)
        if (!candidate.exists()) return candidate
        val dot = fileName.lastIndexOf('.')
        val base = if (dot > 0) fileName.substring(0, dot) else fileName
        val ext = if (dot > 0) fileName.substring(dot) else ""
        var idx = 1
        while (candidate.exists()) {
            candidate = File(dir, "$base($idx)$ext")
            idx++
        }
        return candidate
    }

    companion object {
        fun formatFileSize(bytes: Long): String {
            if (bytes < 1024L) return "${bytes}B"
            val kb = bytes / 1024.0
            if (kb < 1024.0) return String.format("%.1fKB", kb)
            val mb = kb / 1024.0
            if (mb < 1024.0) return String.format("%.1fMB", mb)
            return String.format("%.2fGB", mb / 1024.0)
        }
    }
}
