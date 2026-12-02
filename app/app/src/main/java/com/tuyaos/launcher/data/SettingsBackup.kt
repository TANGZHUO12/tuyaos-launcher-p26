package com.tuyaos.launcher.data

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 更新接口 · 设置备份：把全部设置（Dock、应用分组、壁纸、主题、桌面顺序……）
 * 与备忘录正文导出成一个 JSON 文件，放在桌面目录旁边的 TuyaOS/Backup/ 下，随时可一键导回。
 *
 * 覆盖安装本身不会动这些数据（见 [TuyaSettings] 的更新契约）；这里多留一道保险，
 * 应对卸载重装、换机、恢复出厂这类覆盖安装管不到的情况。桌面文件是共享存储里的真实文件，不需要备份。
 */
class SettingsBackup(
    private val context: Context,
    private val settings: TuyaSettings,
    private val notes: NotesRepository,
    private val desktopRepo: DesktopRepository
) {

    data class Result(val ok: Boolean, val message: String)

    suspend fun export(): Result = withContext(Dispatchers.IO) {
        runCatching {
            val root = JSONObject()
                .put("format", FORMAT)
                .put("schema", TuyaSettings.CURRENT_SCHEMA_VERSION)
                .put("app", context.packageName)
                .put("appVersion", appVersionName())
                .put("exportedAt", System.currentTimeMillis())
            val settingsJson = JSONObject()
            settings.snapshotRaw().forEach { (k, v) ->
                when (v) {
                    is Boolean -> settingsJson.put(k, v)
                    is Int -> settingsJson.put(k, v)
                    is Long -> settingsJson.put(k, v)
                    is Float -> settingsJson.put(k, v.toDouble())
                    is String -> settingsJson.put(k, v)
                    else -> Unit
                }
            }
            root.put("settings", settingsJson)

            val notesJson = JSONArray()
            notesDir().listFiles { f -> f.isFile && f.extension.equals("txt", ignoreCase = true) }
                ?.sortedBy { it.name }?.forEach { f ->
                    notesJson.put(JSONObject().put("name", f.name).put("content", f.readText(Charsets.UTF_8)))
                }
            root.put("notes", notesJson)

            val dir = backupDir().also { if (!it.exists()) it.mkdirs() }
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val out = File(dir, "tuyaos_backup_$stamp.json")
            out.writeText(root.toString(2), Charsets.UTF_8)
            Result(true, out.absolutePath)
        }.getOrElse { Result(false, it.message ?: "导出失败") }
    }

    suspend fun importFrom(uri: Uri): Result = withContext(Dispatchers.IO) {
        runCatching {
            val text = context.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
                ?: return@withContext Result(false, "无法读取所选文件")
            val root = JSONObject(text)
            if (root.optString("format") != FORMAT) return@withContext Result(false, "这不是涂鸦OS 的备份文件")

            val settingsJson = root.optJSONObject("settings") ?: JSONObject()
            val raw = HashMap<String, Any?>()
            settingsJson.keys().forEach { key ->
                when (val v = settingsJson.opt(key)) {
                    is Boolean, is Int, is Long, is String -> raw[key] = v
                    is Number -> raw[key] = v.toFloat()
                    else -> Unit
                }
            }
            settings.restoreRaw(raw)

            var importedNotes = 0
            val notesJson = root.optJSONArray("notes") ?: JSONArray()
            val dir = notesDir().also { if (!it.exists()) it.mkdirs() }
            for (i in 0 until notesJson.length()) {
                val item = notesJson.optJSONObject(i) ?: continue
                val name = item.optString("name")
                if (!name.matches(Regex("[A-Za-z0-9_]+\\.txt"))) continue
                val target = File(dir, name)
                if (target.exists()) continue // 已有的备忘录不覆盖
                target.writeText(item.optString("content"), Charsets.UTF_8)
                importedNotes++
            }
            notes.refresh()
            desktopRepo.refresh()
            Result(true, "已恢复设置" + if (importedNotes > 0) "，并找回 $importedNotes 条备忘录" else "")
        }.getOrElse { Result(false, "导入失败：${it.message ?: "文件格式有误"}") }
    }

    private fun notesDir(): File = File(context.filesDir, NotesRepository.DIR_NAME)

    /** 备份目录放在桌面目录旁：TuyaOS/Backup/（未授权时落在应用私有目录里） */
    private fun backupDir(): File = File(desktopRepo.getDesktopRootDir().parentFile, "Backup")

    private fun appVersionName(): String = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: ""
    }.getOrDefault("")

    companion object {
        const val FORMAT = "tuyaos_backup"
    }
}
