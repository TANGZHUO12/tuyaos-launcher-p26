package com.tuyaos.launcher.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

data class AppFolder(
    val id: String,
    val name: String,
    val packages: List<String>
)

data class DesktopShortcutRef(
    val id: String,
    val name: String,
    val targetPath: String,
    val isDirectory: Boolean,
    val gridIndex: Int = -1
)

data class TuyaConfig(
    val pointerSpeed: Float = 2.5f,               // 0.6f .. 6.0f（基准 2.5，P26 真机实测最顺）
    val verticalGain: Float = 0.7f,               // 0.5f .. 6.0f（基准 0.7，P26 真机实测最顺）
    val verticalNaturalScroll: Boolean = true,    // true = 自然方向(macOS), false = 传统方向
    val horizontalNaturalScroll: Boolean = true,
    val doubleSpaceEnabled: Boolean = true,
    val doubleSpaceWindowMs: Long = 300L,         // 180..480ms
    val doubleSpaceIgnoreInTextInput: Boolean = true,
    val touchpadEngineEnabled: Boolean = true,
    val showVirtualCursor: Boolean = true,
    val cursorStyle: String = "graffiti_b",       // "graffiti_a" | "graffiti_b"
    val darkTheme: Boolean = false,
    val activeWallpaperId: String = "builtin_light", // builtin_light / builtin_dark / custom:<path>
    val customWallpapers: List<String> = emptyList(),
    val dockMaxUserApps: Int = 5,                 // Dock 总数 = 2(应用库+访达) + 5 = 7 个上限
    val dockPackages: List<String> = emptyList(),
    val appFolders: List<AppFolder> = emptyList(),
    val desktopShortcuts: List<DesktopShortcutRef> = emptyList(),
    val desktopOrder: List<String> = emptyList(),
    val touchpadDebugLog: Boolean = false
)

class TuyaSettings(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("tuyaos_settings_v1", Context.MODE_PRIVATE)

    private val _config = MutableStateFlow(load())
    val config: StateFlow<TuyaConfig> = _config.asStateFlow()

    private fun load(): TuyaConfig {
        return TuyaConfig(
            pointerSpeed = prefs.getFloat(KEY_POINTER_SPEED, 2.5f).coerceIn(0.6f, 6f),
            verticalGain = prefs.getFloat(KEY_VERTICAL_GAIN, 0.7f).coerceIn(0.5f, 6f),
            verticalNaturalScroll = prefs.getBoolean(KEY_V_NATURAL, true),
            horizontalNaturalScroll = prefs.getBoolean(KEY_H_NATURAL, true),
            doubleSpaceEnabled = prefs.getBoolean(KEY_DOUBLE_SPACE, true),
            doubleSpaceWindowMs = prefs.getLong(KEY_DOUBLE_SPACE_MS, 300L).coerceIn(180L, 500L),
            doubleSpaceIgnoreInTextInput = prefs.getBoolean(KEY_DOUBLE_SPACE_TEXT_GUARD, true),
            touchpadEngineEnabled = prefs.getBoolean(KEY_TOUCHPAD_ENABLED, true),
            showVirtualCursor = prefs.getBoolean(KEY_SHOW_CURSOR, true),
            cursorStyle = prefs.getString(KEY_CURSOR_STYLE, "graffiti_b") ?: "graffiti_b",
            darkTheme = prefs.getBoolean(KEY_DARK_THEME, false),
            activeWallpaperId = prefs.getString(KEY_ACTIVE_WALLPAPER, null)
                ?: if (prefs.getBoolean(KEY_DARK_THEME, false)) "builtin_dark" else "builtin_light",
            customWallpapers = decodeStringList(prefs.getString(KEY_CUSTOM_WALLPAPERS, null)),
            dockMaxUserApps = prefs.getInt(KEY_DOCK_MAX_USER, 5).coerceIn(3, 6),
            dockPackages = decodeStringList(prefs.getString(KEY_DOCK_PACKAGES, null)),
            appFolders = decodeFolders(prefs.getString(KEY_APP_FOLDERS, null)),
            desktopShortcuts = decodeShortcuts(prefs.getString(KEY_DESKTOP_SHORTCUTS, null)),
            desktopOrder = decodeStringList(prefs.getString(KEY_DESKTOP_ORDER, null)),
            touchpadDebugLog = prefs.getBoolean(KEY_TOUCHPAD_DEBUG, false)
        )
    }

    fun update(transform: (TuyaConfig) -> TuyaConfig) {
        val next = transform(_config.value)
        _config.value = next
        save(next)
    }

    private fun save(c: TuyaConfig) {
        prefs.edit()
            .putFloat(KEY_POINTER_SPEED, c.pointerSpeed)
            .putFloat(KEY_VERTICAL_GAIN, c.verticalGain)
            .putBoolean(KEY_V_NATURAL, c.verticalNaturalScroll)
            .putBoolean(KEY_H_NATURAL, c.horizontalNaturalScroll)
            .putBoolean(KEY_DOUBLE_SPACE, c.doubleSpaceEnabled)
            .putLong(KEY_DOUBLE_SPACE_MS, c.doubleSpaceWindowMs)
            .putBoolean(KEY_DOUBLE_SPACE_TEXT_GUARD, c.doubleSpaceIgnoreInTextInput)
            .putBoolean(KEY_TOUCHPAD_ENABLED, c.touchpadEngineEnabled)
            .putBoolean(KEY_SHOW_CURSOR, c.showVirtualCursor)
            .putString(KEY_CURSOR_STYLE, c.cursorStyle)
            .putBoolean(KEY_DARK_THEME, c.darkTheme)
            .putString(KEY_ACTIVE_WALLPAPER, c.activeWallpaperId)
            .putString(KEY_CUSTOM_WALLPAPERS, encodeStringList(c.customWallpapers))
            .putInt(KEY_DOCK_MAX_USER, c.dockMaxUserApps)
            .putString(KEY_DOCK_PACKAGES, encodeStringList(c.dockPackages))
            .putString(KEY_APP_FOLDERS, encodeFolders(c.appFolders))
            .putString(KEY_DESKTOP_SHORTCUTS, encodeShortcuts(c.desktopShortcuts))
            .putString(KEY_DESKTOP_ORDER, encodeStringList(c.desktopOrder))
            .putBoolean(KEY_TOUCHPAD_DEBUG, c.touchpadDebugLog)
            .apply()
    }

    private fun encodeStringList(list: List<String>): String =
        JSONArray().apply { list.forEach { put(it) } }.toString()

    private fun decodeStringList(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            List(arr.length()) { arr.getString(it) }
        }.getOrDefault(emptyList())
    }

    private fun encodeFolders(folders: List<AppFolder>): String {
        val arr = JSONArray()
        folders.forEach { f ->
            arr.put(JSONObject().apply {
                put("id", f.id)
                put("name", f.name)
                put("packages", JSONArray().apply { f.packages.forEach { put(it) } })
            })
        }
        return arr.toString()
    }

    private fun decodeFolders(raw: String?): List<AppFolder> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            List(arr.length()) { idx ->
                val o = arr.getJSONObject(idx)
                val pArr = o.optJSONArray("packages") ?: JSONArray()
                AppFolder(
                    id = o.getString("id"),
                    name = o.getString("name"),
                    packages = List(pArr.length()) { pArr.getString(it) }
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun encodeShortcuts(list: List<DesktopShortcutRef>): String {
        val arr = JSONArray()
        list.forEach { s ->
            arr.put(JSONObject().apply {
                put("id", s.id)
                put("name", s.name)
                put("targetPath", s.targetPath)
                put("isDirectory", s.isDirectory)
                put("gridIndex", s.gridIndex)
            })
        }
        return arr.toString()
    }

    private fun decodeShortcuts(raw: String?): List<DesktopShortcutRef> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            List(arr.length()) { idx ->
                val o = arr.getJSONObject(idx)
                DesktopShortcutRef(
                    id = o.getString("id"),
                    name = o.getString("name"),
                    targetPath = o.getString("targetPath"),
                    isDirectory = o.optBoolean("isDirectory", false),
                    gridIndex = o.optInt("gridIndex", -1)
                )
            }
        }.getOrDefault(emptyList())
    }

    companion object {
        private const val KEY_POINTER_SPEED = "pointer_speed"
        private const val KEY_VERTICAL_GAIN = "vertical_gain"
        private const val KEY_V_NATURAL = "v_natural_scroll"
        private const val KEY_H_NATURAL = "h_natural_scroll"
        private const val KEY_DOUBLE_SPACE = "double_space_enabled"
        private const val KEY_DOUBLE_SPACE_MS = "double_space_ms"
        private const val KEY_DOUBLE_SPACE_TEXT_GUARD = "double_space_text_guard"
        private const val KEY_TOUCHPAD_ENABLED = "touchpad_engine_enabled"
        private const val KEY_SHOW_CURSOR = "show_virtual_cursor"
        private const val KEY_CURSOR_STYLE = "cursor_style"
        private const val KEY_DARK_THEME = "dark_theme"
        private const val KEY_ACTIVE_WALLPAPER = "active_wallpaper_id"
        private const val KEY_CUSTOM_WALLPAPERS = "custom_wallpapers"
        private const val KEY_DOCK_MAX_USER = "dock_max_user"
        private const val KEY_DOCK_PACKAGES = "dock_packages"
        private const val KEY_APP_FOLDERS = "app_folders"
        private const val KEY_DESKTOP_SHORTCUTS = "desktop_shortcuts"
        private const val KEY_DESKTOP_ORDER = "desktop_order"
        private const val KEY_TOUCHPAD_DEBUG = "touchpad_debug_log"
    }
}
