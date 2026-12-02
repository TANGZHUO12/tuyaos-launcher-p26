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
    val exists: Boolean = true
)

class DesktopRepository(
    private val context: Context,
    private val settings: TuyaSettings
) {
    private val _items = MutableStateFlow<List<DesktopItem>>(emptyList())
    val items: StateFlow<List<DesktopItem>> = _items.asStateFlow()

    fun hasAllFilesAccess(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else true

    fun getDesktopRootDir(): File {
        val dir = if (hasAllFilesAccess()) {
            // 规范独立路径：/storage/emulated/0/TuyaOS/Desktop，真实文件与文件夹直接存放在这里
            File(Environment.getExternalStorageDirectory(), "TuyaOS/Desktop")
        } else {
            File(context.getExternalFilesDir(null) ?: context.filesDir, "TuyaOS/Desktop")
        }
        if (!dir.exists()) {
            runCatching { dir.mkdirs() }
        }
        return dir
    }

    suspend fun refresh() = withContext(Dispatchers.IO) {
        val root = getDesktopRootDir()
        val realFiles = root.listFiles()?.toList().orEmpty()
            .filter { !it.name.startsWith(".") }
            .map { file ->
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

        val orderMap = settings.config.value.desktopOrder
            .withIndex()
            .associate { (idx, id) -> id to idx }

        val combined = (realFiles + shortcuts).sortedWith(
            compareBy<DesktopItem> { orderMap[it.id] ?: Int.MAX_VALUE }
                .thenByDescending { it.isDirectory }
                .thenBy { it.name.lowercase() }
        )

        _items.value = combined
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
            if (ok) refresh()
            ok
        }
    }

    suspend fun removeItem(item: DesktopItem, deleteRealFile: Boolean = false): Boolean = withContext(Dispatchers.IO) {
        if (item.isShortcut) {
            val sid = item.id.removePrefix("shortcut:")
            settings.update { cfg ->
                cfg.copy(desktopShortcuts = cfg.desktopShortcuts.filterNot { it.id == sid })
            }
            refresh()
            true
        } else if (deleteRealFile) {
            val ok = runCatching { File(item.path).deleteRecursively() }.getOrDefault(false)
            if (ok) refresh()
            ok
        } else false
    }

    fun moveItemOrder(fromIndex: Int, toIndex: Int) {
        val current = _items.value.toMutableList()
        if (fromIndex !in current.indices || toIndex !in current.indices || fromIndex == toIndex) return
        val moved = current.removeAt(fromIndex)
        current.add(toIndex, moved)
        _items.value = current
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
        fun isEditableTextFile(file: File): Boolean {
            if (file.isDirectory) return false
            val ext = file.extension.lowercase()
            return ext in setOf("txt", "md", "markdown") && file.length() <= 2_000_000L
        }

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
