package com.tuyaos.launcher.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.math.abs

data class NoteItem(
    val id: String,
    val title: String,
    val preview: String,
    val createdAt: Long,
    val updatedAt: Long,
    val charCount: Int
)

/**
 * 内置「备忘录」仓库：每条备忘录就是一个 UTF-8 文本文件，存放在应用内部存储 files/Notes/。
 * - 不依赖任何权限，覆盖安装更新后原样保留
 * - 写入先落临时文件再原子替换，断电 / 被杀也不会留下写了一半的文件
 * - 标题取正文第一行，摘要取后面的第一段文字
 */
class NotesRepository(private val context: Context) {

    private val _notes = MutableStateFlow<List<NoteItem>>(emptyList())
    val notes: StateFlow<List<NoteItem>> = _notes.asStateFlow()

    /** 自动保存与关闭时的落盘可能同时发生，写操作必须串行，避免互相覆盖临时文件 */
    private val writeMutex = Mutex()

    private val dir: File
        get() = File(context.filesDir, DIR_NAME).also { if (!it.exists()) it.mkdirs() }

    fun newId(): String = "${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(8)}"

    suspend fun refresh() = withContext(Dispatchers.IO) {
        val list = dir.listFiles { f -> f.isFile && f.extension.equals("txt", ignoreCase = true) }
            ?.toList().orEmpty()
            .mapNotNull { file ->
                runCatching { parse(file.nameWithoutExtension, file.readText(Charsets.UTF_8), file.lastModified()) }
                    .getOrNull()
            }
            .sortedWith(compareByDescending<NoteItem> { it.updatedAt }.thenByDescending { it.createdAt })
        _notes.value = list
    }

    suspend fun exists(id: String): Boolean = withContext(Dispatchers.IO) { fileOf(id).exists() }

    suspend fun read(id: String): String = withContext(Dispatchers.IO) {
        val f = fileOf(id)
        if (f.exists()) f.readText(Charsets.UTF_8) else ""
    }

    suspend fun write(id: String, content: String) = writeMutex.withLock {
        withContext(Dispatchers.IO) {
            val target = fileOf(id)
            val tmp = File(target.parentFile, "${target.name}.${System.nanoTime()}.tmp")
            tmp.writeText(content, Charsets.UTF_8)
            if (!tmp.renameTo(target)) {
                target.writeText(content, Charsets.UTF_8)
                tmp.delete()
            }
        }
    }

    suspend fun delete(id: String) = writeMutex.withLock {
        withContext(Dispatchers.IO) { fileOf(id).delete() }
    }

    /** id 只允许字母数字下划线，杜绝路径穿越 */
    private fun fileOf(id: String): File {
        require(id.isNotEmpty() && id.all { it.isLetterOrDigit() || it == '_' }) { "非法的备忘录 id" }
        return File(dir, "$id.txt")
    }

    companion object {
        const val DIR_NAME = "Notes"

        fun parse(id: String, text: String, updatedAt: Long): NoteItem {
            val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
            val title = (lines.firstOrNull() ?: "无标题").take(40)
            val preview = lines.drop(1).take(2).joinToString("  ").take(64)
            val createdAt = id.substringBefore('_').toLongOrNull()
                ?.takeIf { it > 1_000_000_000_000L && abs(it - System.currentTimeMillis()) < 100L * 365L * 24L * 3600L * 1000L }
                ?: updatedAt
            return NoteItem(
                id = id,
                title = title,
                preview = preview,
                createdAt = createdAt,
                updatedAt = updatedAt,
                charCount = text.length
            )
        }

        fun formatDateTime(ms: Long): String {
            if (ms <= 0L) return ""
            val dayFormat = SimpleDateFormat("yyyyMMdd", Locale.getDefault())
            val sameDay = dayFormat.format(Date(ms)) == dayFormat.format(Date())
            val pattern = if (sameDay) "HH:mm" else "MM-dd HH:mm"
            return SimpleDateFormat(pattern, Locale.getDefault()).format(Date(ms))
        }
    }
}
