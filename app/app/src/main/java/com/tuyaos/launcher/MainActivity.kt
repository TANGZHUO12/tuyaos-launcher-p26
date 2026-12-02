package com.tuyaos.launcher

import android.graphics.BitmapFactory
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.FrameMetrics
import android.view.InputDevice
import android.view.MotionEvent
import android.view.Window
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.tuyaos.launcher.data.AppRepository
import com.tuyaos.launcher.data.DesktopRepository
import com.tuyaos.launcher.data.SystemStatsMonitor
import com.tuyaos.launcher.data.TombstoneRepository
import com.tuyaos.launcher.data.TuyaNotificationBus
import com.tuyaos.launcher.data.WallpaperRepository
import com.tuyaos.launcher.input.CursorStateBus
import com.tuyaos.launcher.input.TuyaInputService
import com.tuyaos.launcher.permissions.PermissionManager
import com.tuyaos.launcher.ui.components.AppDrawerOverlay
import com.tuyaos.launcher.ui.components.DesktopCanvas
import com.tuyaos.launcher.ui.components.FinderOverlay
import com.tuyaos.launcher.ui.components.LeftDockBar
import com.tuyaos.launcher.ui.components.MacNotificationStack
import com.tuyaos.launcher.ui.components.RightTombstoneBar
import com.tuyaos.launcher.ui.components.SettingsOverlay
import com.tuyaos.launcher.ui.components.TextPreviewEditorOverlay
import com.tuyaos.launcher.ui.components.TopMenuBar
import com.tuyaos.launcher.ui.theme.TuyaTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.roundToInt

private enum class ActiveOverlay {
    NONE,
    APP_DRAWER,
    FINDER,
    SETTINGS
}

class MainActivity : ComponentActivity() {

    private lateinit var appRepo: AppRepository
    private lateinit var tombstoneRepo: TombstoneRepository
    private lateinit var desktopRepo: DesktopRepository
    private lateinit var wallpaperRepo: WallpaperRepository
    private lateinit var statsMonitor: SystemStatsMonitor
    private lateinit var permissionManager: PermissionManager

    private val frameMetricsListener = Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
        val drawNs = metrics.getMetric(FrameMetrics.DRAW_DURATION)
        val syncNs = metrics.getMetric(FrameMetrics.SYNC_DURATION)
        val cmdNs = metrics.getMetric(FrameMetrics.COMMAND_ISSUE_DURATION)
        val activeRenderNs = (drawNs + syncNs + cmdNs).coerceAtLeast(0L)
        if (activeRenderNs > 0L) {
            statsMonitor.reportFrameDurationMs(activeRenderNs / 1_000_000f)
        }
    }

    private var resumeTrigger by mutableStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableImmersiveDesktopMode()

        val settings = TuyaApp.instance.settings
        appRepo = AppRepository(this)
        tombstoneRepo = TombstoneRepository(this)
        desktopRepo = DesktopRepository(this, settings)
        wallpaperRepo = WallpaperRepository(this, settings)
        statsMonitor = SystemStatsMonitor(this)
        permissionManager = PermissionManager(this)

        window.addOnFrameMetricsAvailableListener(frameMetricsListener, Handler(Looper.getMainLooper()))

        // 启动时将初始光标设在屏幕中央
        val dm = resources.displayMetrics
        CursorStateBus.publish(dm.widthPixels * 0.5f, dm.heightPixels * 0.45f, true)

        setContent {
            TuyaDesktopRoot(
                appRepo = appRepo,
                tombstoneRepo = tombstoneRepo,
                desktopRepo = desktopRepo,
                wallpaperRepo = wallpaperRepo,
                statsMonitor = statsMonitor,
                permissionManager = permissionManager,
                resumeTick = resumeTrigger
            )
        }
    }

    override fun dispatchGenericMotionEvent(ev: MotionEvent): Boolean {
        val src = ev.source
        val isPadOrMouse = (src and InputDevice.SOURCE_MOUSE) == InputDevice.SOURCE_MOUSE ||
            (src and InputDevice.SOURCE_TOUCHPAD) == InputDevice.SOURCE_TOUCHPAD
        if (isPadOrMouse && TuyaInputService.instance == null) {
            if (ev.actionMasked == MotionEvent.ACTION_HOVER_MOVE || ev.actionMasked == MotionEvent.ACTION_MOVE) {
                CursorStateBus.publish(ev.rawX, ev.rawY, true)
            }
        }
        return super.dispatchGenericMotionEvent(ev)
    }

    override fun onResume() {
        super.onResume()
        enableImmersiveDesktopMode()
        resumeTrigger++
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) enableImmersiveDesktopMode()
    }

    override fun onDestroy() {
        runCatching { window.removeOnFrameMetricsAvailableListener(frameMetricsListener) }
        super.onDestroy()
    }

    private fun enableImmersiveDesktopMode() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.statusBars() or WindowInsetsCompat.Type.navigationBars())
    }
}

@Composable
private fun TuyaDesktopRoot(
    appRepo: AppRepository,
    tombstoneRepo: TombstoneRepository,
    desktopRepo: DesktopRepository,
    wallpaperRepo: WallpaperRepository,
    statsMonitor: SystemStatsMonitor,
    permissionManager: PermissionManager,
    resumeTick: Int
) {
    val settings = TuyaApp.instance.settings
    val config by settings.config.collectAsState()
    val installedApps by appRepo.apps.collectAsState()
    val recentEntries by tombstoneRepo.entries.collectAsState()
    val desktopItems by desktopRepo.items.collectAsState()
    val notifications by TuyaNotificationBus.notifications.collectAsState()

    val scope = rememberCoroutineScope()
    var activeOverlay by remember { mutableStateOf(ActiveOverlay.NONE) }
    var finderTargetPath by remember { mutableStateOf(desktopRepo.getDesktopRootDir().absolutePath) }
    var finderAddToDesktopMode by remember { mutableStateOf(false) }
    var previewEditorFile by remember { mutableStateOf<File?>(null) }
    var notificationCenterOpen by remember { mutableStateOf(false) }
    var permissionSummary by remember { mutableStateOf(permissionManager.inspect()) }

    // 自定义壁纸图片选择器
    val wallpaperPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch { wallpaperRepo.importWallpaperFromUri(uri) }
        }
    }

    BackHandler(enabled = true) {
        when {
            previewEditorFile != null -> previewEditorFile = null
            notificationCenterOpen -> notificationCenterOpen = false
            activeOverlay != ActiveOverlay.NONE -> activeOverlay = ActiveOverlay.NONE
            else -> Unit
        }
    }

    LaunchedEffect(Unit) {
        appRepo.refresh()
        if (settings.config.value.dockPackages.isEmpty()) {
            val initial = appRepo.pickInitialDockApps(settings.config.value.dockMaxUserApps)
            if (initial.isNotEmpty()) {
                settings.update { it.copy(dockPackages = initial) }
            }
        }
        desktopRepo.refresh()
        tombstoneRepo.refresh(appRepo.apps.value.map { it.packageName }.toSet())
    }

    LaunchedEffect(resumeTick) {
        permissionSummary = permissionManager.inspect()
        desktopRepo.refresh()
        tombstoneRepo.refresh(appRepo.apps.value.map { it.packageName }.toSet())
    }

    // 左侧最近访问栏实时刷新：每 2 秒同步最新使用记录
    LaunchedEffect(Unit) {
        while (true) {
            delay(2000L)
            tombstoneRepo.refresh(appRepo.apps.value.map { it.packageName }.toSet())
        }
    }

    LaunchedEffect(Unit) {
        while (true) {
            statsMonitor.sample()
            delay(1200L)
        }
    }

    LaunchedEffect(config.touchpadEngineEnabled, config.showVirtualCursor, config.cursorStyle) {
        TuyaInputService.instance?.applyOverrideEnabled(config.touchpadEngineEnabled)
        TuyaInputService.instance?.updateCursorVisibility(config.touchpadEngineEnabled && config.showVirtualCursor)
        TuyaInputService.instance?.updateCursorStyle(config.cursorStyle)
    }

    val appMap = remember(installedApps) { installedApps.associateBy { it.packageName } }
    val dockApps = remember(config.dockPackages, appMap) {
        config.dockPackages.mapNotNull { appMap[it] }
    }

    val customWallpaperBitmap = remember(config.activeWallpaperId) {
        if (config.activeWallpaperId.startsWith(WallpaperRepository.CUSTOM_PREFIX)) {
            val path = config.activeWallpaperId.removePrefix(WallpaperRepository.CUSTOM_PREFIX)
            runCatching {
                val f = File(path)
                if (f.exists()) BitmapFactory.decodeFile(path)?.asImageBitmap() else null
            }.getOrNull()
        } else null
    }

    fun launchApp(packageName: String) {
        if (appRepo.launchApp(packageName)) {
            tombstoneRepo.recordLaunch(packageName)
        }
    }

    TuyaTheme(darkTheme = config.darkTheme) {
        Box(modifier = Modifier.fillMaxSize()) {
            // 1. 壁纸底图
            if (customWallpaperBitmap != null) {
                Image(
                    bitmap = customWallpaperBitmap,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                val resId = if (config.activeWallpaperId == WallpaperRepository.BUILTIN_DARK) {
                    R.drawable.wallpaper_dark
                } else {
                    R.drawable.wallpaper_light
                }
                Image(
                    painter = painterResource(resId),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }

            // 2. macOS 级三栏桌面结构：左侧「最近访问」 | 中间「文件桌面」 | 右侧「Dock」
            Column(modifier = Modifier.fillMaxSize()) {
                TopMenuBar(
                    statsFlow = statsMonitor.stats,
                    permissionSummary = permissionSummary,
                    unreadNotificationCount = notifications.size,
                    onRefreshDesktop = {
                        scope.launch {
                            appRepo.refresh()
                            desktopRepo.refresh()
                            tombstoneRepo.refresh(appRepo.apps.value.map { it.packageName }.toSet())
                            permissionSummary = permissionManager.inspect()
                        }
                    },
                    onOpenSettings = {
                        notificationCenterOpen = false
                        permissionSummary = permissionManager.inspect()
                        activeOverlay = ActiveOverlay.SETTINGS
                    },
                    onToggleNotificationCenter = {
                        notificationCenterOpen = !notificationCenterOpen
                    },
                    onSwitchStockLauncher = {
                        permissionManager.switchToStockLauncher()
                    }
                )

                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    // 左侧：竖向「最近访问」栏（与 Dock 同宽 62dp，无数量上限，悬停向右放大）
                    RightTombstoneBar(
                        entries = recentEntries,
                        appLookup = { appMap[it] },
                        onLaunchApp = { launchApp(it) },
                        onDismissEntry = { tombstoneRepo.dismiss(it) },
                        onOpenAppInfo = { permissionManager.openAppDetails(it) },
                        onClearAll = { tombstoneRepo.clearAll() }
                    )

                    // 中间：4 列规范网格文件桌面（直接存放真实文件/文件夹，点 MD/TXT 弹非全屏编辑器）
                    DesktopCanvas(
                        items = desktopItems,
                        onOpenFolder = { path ->
                            finderTargetPath = path
                            finderAddToDesktopMode = false
                            activeOverlay = ActiveOverlay.FINDER
                        },
                        onOpenFile = { item ->
                            val target = File(item.path)
                            if (DesktopRepository.isEditableTextFile(target)) {
                                previewEditorFile = target
                            } else {
                                desktopRepo.openFileWithSystem(target)
                            }
                        },
                        onOpenFileExternal = { item ->
                            desktopRepo.openFileWithSystem(File(item.path))
                        },
                        onCreateFolder = { name ->
                            scope.launch { desktopRepo.createDesktopFolder(name) }
                        },
                        onCreateDocument = { name, ext ->
                            scope.launch {
                                val created = desktopRepo.createDesktopTextFile(name, ext)
                                if (created != null) {
                                    previewEditorFile = created
                                }
                            }
                        },
                        onOpenFinderToAdd = {
                            finderTargetPath = android.os.Environment.getExternalStorageDirectory().absolutePath
                            finderAddToDesktopMode = true
                            activeOverlay = ActiveOverlay.FINDER
                        },
                        onRenameItem = { item, newName ->
                            scope.launch { desktopRepo.renameItem(item, newName) }
                        },
                        onRemoveItem = { item, deleteReal ->
                            scope.launch { desktopRepo.removeItem(item, deleteReal) }
                        },
                        onMoveItem = { from, to ->
                            desktopRepo.moveItemOrder(from, to)
                        },
                        modifier = Modifier.weight(1f)
                    )

                    // 右侧：竖向 macOS 级 Dock 栏（应用库 + 访达 + 常用应用，悬停向左放大）
                    LeftDockBar(
                        dockApps = dockApps,
                        maxUserApps = config.dockMaxUserApps,
                        onOpenAppDrawer = {
                            notificationCenterOpen = false
                            activeOverlay = ActiveOverlay.APP_DRAWER
                        },
                        onOpenFinder = {
                            notificationCenterOpen = false
                            finderTargetPath = desktopRepo.getDesktopRootDir().absolutePath
                            finderAddToDesktopMode = false
                            activeOverlay = ActiveOverlay.FINDER
                        },
                        onLaunchApp = { launchApp(it) },
                        onUnpinApp = { pkg ->
                            settings.update { it.copy(dockPackages = it.dockPackages - pkg) }
                        },
                        onOpenAppInfo = { permissionManager.openAppDetails(it) },
                        onOpenSettings = {
                            permissionSummary = permissionManager.inspect()
                            activeOverlay = ActiveOverlay.SETTINGS
                        }
                    )
                }
            }

            // 3. macOS 风格右上角通知横幅 & 通知中心（位于右侧 Dock 内侧、顶条正下方）
            MacNotificationStack(
                notifications = notifications,
                centerOpen = notificationCenterOpen,
                hasNotificationPermission = permissionManager.isNotificationListenerEnabled(),
                onRequestPermission = {
                    permissionManager.openSettingFor(PermissionManager.ID_NOTIFICATION_LISTENER)
                },
                onCloseCenter = { notificationCenterOpen = false },
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 38.dp, end = 64.dp)
            )

            // 4. 顶层功能浮窗（应用库 / 内置访达 / 分类设置中心）
            when (activeOverlay) {
                ActiveOverlay.APP_DRAWER -> {
                    AppDrawerOverlay(
                        apps = installedApps,
                        dockPackages = config.dockPackages,
                        dockMaxUserApps = config.dockMaxUserApps,
                        folders = config.appFolders,
                        onLaunchApp = { launchApp(it) },
                        onToggleDockPin = { pkg ->
                            settings.update { cfg ->
                                val list = cfg.dockPackages.toMutableList()
                                if (pkg in list) {
                                    list.remove(pkg)
                                } else {
                                    if (list.size >= cfg.dockMaxUserApps && list.isNotEmpty()) {
                                        list.removeAt(list.lastIndex)
                                    }
                                    list.add(pkg)
                                }
                                cfg.copy(dockPackages = list)
                            }
                        },
                        onCreateFolder = { f ->
                            settings.update { it.copy(appFolders = it.appFolders + f) }
                        },
                        onUpdateFolder = { updated ->
                            settings.update { cfg ->
                                cfg.copy(appFolders = cfg.appFolders.map { if (it.id == updated.id) updated else it })
                            }
                        },
                        onDeleteFolder = { id ->
                            settings.update { cfg ->
                                cfg.copy(appFolders = cfg.appFolders.filterNot { it.id == id })
                            }
                        },
                        onOpenAppInfo = { permissionManager.openAppDetails(it) },
                        onClose = { activeOverlay = ActiveOverlay.NONE }
                    )
                }

                ActiveOverlay.FINDER -> {
                    FinderOverlay(
                        initialPath = finderTargetPath,
                        desktopRootDir = desktopRepo.getDesktopRootDir(),
                        hasAllFilesAccess = desktopRepo.hasAllFilesAccess(),
                        addToDesktopMode = finderAddToDesktopMode,
                        onRequestFilePermission = {
                            permissionManager.openSettingFor(PermissionManager.ID_ALL_FILES)
                        },
                        onOpenTextPreview = { file ->
                            previewEditorFile = file
                        },
                        onOpenWithSystem = { file -> desktopRepo.openFileWithSystem(file) },
                        onCopyToDesktop = { file -> desktopRepo.copyToDesktop(file) != null },
                        onMoveToDesktop = { file -> desktopRepo.moveToDesktop(file) != null },
                        onPinToDesktop = { file ->
                            scope.launch { desktopRepo.addShortcutToDesktop(file) }
                        },
                        onClose = {
                            activeOverlay = ActiveOverlay.NONE
                            scope.launch { desktopRepo.refresh() }
                        }
                    )
                }

                ActiveOverlay.SETTINGS -> {
                    SettingsOverlay(
                        config = config,
                        desktopPath = desktopRepo.getDesktopRootDir().absolutePath,
                        permissionSummary = permissionSummary,
                        onUpdateConfig = { transform -> settings.update(transform) },
                        onPickCustomWallpaper = {
                            wallpaperPicker.launch(arrayOf("image/*"))
                        },
                        onDeleteCustomWallpaper = { path ->
                            scope.launch { wallpaperRepo.deleteCustomWallpaper(path) }
                        },
                        onOpenPermissionSetting = { id -> permissionManager.openSettingFor(id) },
                        onRefreshPermissions = { permissionSummary = permissionManager.inspect() },
                        onSwitchStockLauncher = { permissionManager.switchToStockLauncher() },
                        onOpenDefaultHomeSettings = {
                            permissionManager.openSettingFor(PermissionManager.ID_DEFAULT_HOME)
                        },
                        onClose = { activeOverlay = ActiveOverlay.NONE }
                    )
                }

                ActiveOverlay.NONE -> Unit
            }

            // 5. 非全屏浮窗文本预览与批注编辑器（MD / TXT，可盖在桌面或访达上方）
            previewEditorFile?.let { editingFile ->
                TextPreviewEditorOverlay(
                    file = editingFile,
                    onOpenWithSystem = { f -> desktopRepo.openFileWithSystem(f) },
                    onSaved = {
                        scope.launch { desktopRepo.refresh() }
                    },
                    onClose = {
                        previewEditorFile = null
                        scope.launch { desktopRepo.refresh() }
                    }
                )
            }

            // 6. 桌面内本地涂鸦手绘箭头光标（当无障碍全局层尚未启动时自动兜底展示）
            if (config.touchpadEngineEnabled && config.showVirtualCursor && TuyaInputService.instance == null) {
                LocalGraffitiCursorLayer(cursorStyle = config.cursorStyle)
            }
        }
    }
}

@Composable
private fun LocalGraffitiCursorLayer(cursorStyle: String) {
    var cx by remember { mutableFloatStateOf(CursorStateBus.x) }
    var cy by remember { mutableFloatStateOf(CursorStateBus.y) }

    DisposableEffect(Unit) {
        val listener: (Float, Float, Boolean) -> Unit = { x, y, _ ->
            cx = x
            cy = y
        }
        CursorStateBus.addListener(listener)
        onDispose { CursorStateBus.removeListener(listener) }
    }

    Image(
        painter = painterResource(
            if (cursorStyle == "graffiti_a") R.drawable.ic_tuya_cursor_a else R.drawable.ic_tuya_cursor_b
        ),
        contentDescription = null,
        modifier = Modifier
            .offset { IntOffset(cx.roundToInt(), cy.roundToInt()) }
            .size(22.dp)
    )
}
