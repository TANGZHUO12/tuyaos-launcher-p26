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
    val darkTheme: Boolean = false,
    val activeWallpaperId: String = "builtin_light", // builtin_light / builtin_dark / custom:<path>
    val customWallpapers: List<String> = emptyList(),
    val dockMaxUserApps: Int = 5,                 // 常用应用上限，设置里可选 4 / 5 / 6 / 7
    val dockPackages: List<String> = emptyList(),
    val appFolders: List<AppFolder> = emptyList(),
    val desktopShortcuts: List<DesktopShortcutRef> = emptyList(),
    val desktopOrder: List<String> = emptyList(),
    // APP 竖屏：名单里的 App 从涂鸦OS 打开时进入左右分屏，以竖长条窗口运行
    val portraitSplitPackages: List<String> = emptyList(),
    val portraitSplitSide: String = "left",              // "left" | "right"（默认左：单步流程，最稳）
    val portraitCurtainPreset: String = "auto",            // 帘幕预设 id
    // 顶条显示：性能监控与「轻触锁屏」二选一（也可都关）
    val showPerfMonitor: Boolean = true,
    val showLockBar: Boolean = false
)

/**
 * 涂鸦OS 设置仓库，同时承担「覆盖更新不丢数据」的迁移职责。
 *
 * 更新契约（后续每次发版都要遵守）：
 * 1. SharedPreferences 文件名 [PREFS_NAME] 永不改名；已有键名不改、不换类型。
 * 2. 新增配置一律给默认值；删除配置只删代码引用，由对应版本的迁移步骤清理旧键。
 * 3. 结构一旦调整（删字段 / 改含义）：[CURRENT_SCHEMA_VERSION] +1，并在 [runMigrations] 里补一条转换。
 * 4. 覆盖安装（同包名同签名）后 [runMigrations] 首次启动自动执行，Dock、分组、壁纸、桌面顺序原样保留。
 */
class TuyaSettings(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _config: MutableStateFlow<TuyaConfig>

    init {
        runMigrations()
        _config = MutableStateFlow(load())
    }

    val config: StateFlow<TuyaConfig> = _config.asStateFlow()

    fun update(transform: (TuyaConfig) -> TuyaConfig) {
        val next = transform(_config.value)
        _config.value = next
        save(next)
    }

    /** 外部（备份导入）直接改写了 SharedPreferences 后调用，重新读取全部配置 */
    fun reload() {
        _config.value = load()
    }

    /** 备份导出用：返回底层全部原始键值 */
    fun snapshotRaw(): Map<String, Any?> = HashMap(prefs.all)

    /** 备份导入用：按原类型写回原始键值（只接受本仓库认识的键） */
    fun restoreRaw(raw: Map<String, Any?>) {
        val editor = prefs.edit()
        raw.forEach { (key, value) ->
            if (key !in ALL_KEYS || value == null) return@forEach
            when (value) {
                is Boolean -> editor.putBoolean(key, value)
                is Int -> editor.putInt(key, value)
                is Long -> editor.putLong(key, value)
                is Float -> editor.putFloat(key, value)
                is String -> editor.putString(key, value)
                else -> return@forEach
            }
        }
        editor.putInt(KEY_SCHEMA_VERSION, CURRENT_SCHEMA_VERSION).apply()
        reload()
    }

    private fun runMigrations() {
        val from = prefs.getInt(KEY_SCHEMA_VERSION, 1)
        if (from >= CURRENT_SCHEMA_VERSION) return
        var v = from
        while (v < CURRENT_SCHEMA_VERSION) {
            when (v) {
                // v1.5.0：改为纯触屏，去掉鼠标模式（触控板 / 光标）与双击空格，清掉相关旧键；
                // Dock、分组、壁纸、主题、桌面顺序等键原样保留
                1 -> prefs.edit()
                    .remove("pointer_speed")
                    .remove("vertical_gain")
                    .remove("v_natural_scroll")
                    .remove("h_natural_scroll")
                    .remove("touchpad_engine_enabled")
                    .remove("show_virtual_cursor")
                    .remove("cursor_style")
                    .remove("touchpad_debug_log")
                    .remove("double_space_enabled")
                    .remove("double_space_ms")
                    .remove("double_space_text_guard")
                    .apply()
            }
            v++
        }
        prefs.edit().putInt(KEY_SCHEMA_VERSION, CURRENT_SCHEMA_VERSION).apply()
    }

    private fun load(): TuyaConfig {
        return TuyaConfig(
            darkTheme = prefs.getBoolean(KEY_DARK_THEME, false),
            activeWallpaperId = prefs.getString(KEY_ACTIVE_WALLPAPER, null)
                ?: if (prefs.getBoolean(KEY_DARK_THEME, false)) "builtin_dark" else "builtin_light",
            customWallpapers = decodeStringList(prefs.getString(KEY_CUSTOM_WALLPAPERS, null)),
            dockMaxUserApps = prefs.getInt(KEY_DOCK_MAX_USER, 5).coerceIn(3, 7),
            dockPackages = decodeStringList(prefs.getString(KEY_DOCK_PACKAGES, null)),
            appFolders = decodeFolders(prefs.getString(KEY_APP_FOLDERS, null)),
            desktopShortcuts = decodeShortcuts(prefs.getString(KEY_DESKTOP_SHORTCUTS, null)),
            desktopOrder = decodeStringList(prefs.getString(KEY_DESKTOP_ORDER, null)),
            portraitSplitPackages = decodeStringList(prefs.getString(KEY_PORTRAIT_SPLIT_PACKAGES, null)),
            portraitSplitSide = prefs.getString(KEY_PORTRAIT_SPLIT_SIDE, null) ?: "left",
            portraitCurtainPreset = prefs.getString(KEY_PORTRAIT_CURTAIN, null) ?: "auto",
            showPerfMonitor = prefs.getBoolean(KEY_SHOW_PERF_MONITOR, true),
            showLockBar = prefs.getBoolean(KEY_SHOW_LOCK_BAR, false)
        )
    }

    private fun save(c: TuyaConfig) {
        prefs.edit()
            .putBoolean(KEY_DARK_THEME, c.darkTheme)
            .putString(KEY_ACTIVE_WALLPAPER, c.activeWallpaperId)
            .putString(KEY_CUSTOM_WALLPAPERS, encodeStringList(c.customWallpapers))
            .putInt(KEY_DOCK_MAX_USER, c.dockMaxUserApps)
            .putString(KEY_DOCK_PACKAGES, encodeStringList(c.dockPackages))
            .putString(KEY_APP_FOLDERS, encodeFolders(c.appFolders))
            .putString(KEY_DESKTOP_SHORTCUTS, encodeShortcuts(c.desktopShortcuts))
            .putString(KEY_DESKTOP_ORDER, encodeStringList(c.desktopOrder))
            .putString(KEY_PORTRAIT_SPLIT_PACKAGES, encodeStringList(c.portraitSplitPackages))
            .putString(KEY_PORTRAIT_SPLIT_SIDE, c.portraitSplitSide)
            .putString(KEY_PORTRAIT_CURTAIN, c.portraitCurtainPreset)
            .putBoolean(KEY_SHOW_PERF_MONITOR, c.showPerfMonitor)
            .putBoolean(KEY_SHOW_LOCK_BAR, c.showLockBar)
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
        const val PREFS_NAME = "tuyaos_settings_v1"

        /** 当前设置结构版本：每次需要迁移的改动 +1 */
        const val CURRENT_SCHEMA_VERSION = 2


        private const val KEY_SCHEMA_VERSION = "schema_version"
        private const val KEY_DARK_THEME = "dark_theme"
        private const val KEY_ACTIVE_WALLPAPER = "active_wallpaper_id"
        private const val KEY_CUSTOM_WALLPAPERS = "custom_wallpapers"
        private const val KEY_DOCK_MAX_USER = "dock_max_user"
        private const val KEY_DOCK_PACKAGES = "dock_packages"
        private const val KEY_APP_FOLDERS = "app_folders"
        private const val KEY_DESKTOP_SHORTCUTS = "desktop_shortcuts"
        private const val KEY_DESKTOP_ORDER = "desktop_order"
        private const val KEY_PORTRAIT_SPLIT_PACKAGES = "portrait_split_packages"
        private const val KEY_PORTRAIT_SPLIT_SIDE = "portrait_split_side"
        private const val KEY_PORTRAIT_CURTAIN = "portrait_curtain_preset"
        private const val KEY_SHOW_PERF_MONITOR = "show_perf_monitor"
        private const val KEY_SHOW_LOCK_BAR = "show_lock_bar"

        /** 备份导入时允许写回的键（不含 schema_version，它总是写为当前版本） */
        private val ALL_KEYS = setOf(
            KEY_DARK_THEME, KEY_ACTIVE_WALLPAPER, KEY_CUSTOM_WALLPAPERS,
            KEY_DOCK_MAX_USER, KEY_DOCK_PACKAGES, KEY_APP_FOLDERS,
            KEY_DESKTOP_SHORTCUTS, KEY_DESKTOP_ORDER,
            KEY_PORTRAIT_SPLIT_PACKAGES, KEY_PORTRAIT_SPLIT_SIDE, KEY_PORTRAIT_CURTAIN,
            KEY_SHOW_PERF_MONITOR, KEY_SHOW_LOCK_BAR
        )
    }
}
