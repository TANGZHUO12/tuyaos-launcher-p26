package com.tuyaos.launcher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.FrameMetrics
import android.view.Window
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.tuyaos.launcher.data.AppRepository
import com.tuyaos.launcher.data.DesktopRepository
import com.tuyaos.launcher.data.FileKind
import com.tuyaos.launcher.data.FileTypes
import com.tuyaos.launcher.data.NotesRepository
import com.tuyaos.launcher.data.SettingsBackup
import com.tuyaos.launcher.data.SystemStatsMonitor
import com.tuyaos.launcher.data.TombstoneRepository
import com.tuyaos.launcher.data.TuyaNotificationBus
import com.tuyaos.launcher.data.UpdateRepository
import com.tuyaos.launcher.data.UpdateUiState
import com.tuyaos.launcher.data.UsbDriveRepository
import com.tuyaos.launcher.data.WallpaperRepository
import com.tuyaos.launcher.admin.ScreenLockController
import com.tuyaos.launcher.permissions.PermissionManager
import com.tuyaos.launcher.ui.components.AppDrawerOverlay
import com.tuyaos.launcher.ui.components.BuiltInApp
import com.tuyaos.launcher.ui.components.DesktopCanvas
import com.tuyaos.launcher.ui.components.DesktopWallpaper
import com.tuyaos.launcher.ui.components.FinderOverlay
import com.tuyaos.launcher.ui.components.ImageViewerOverlay
import com.tuyaos.launcher.ui.components.LeftDockBar
import com.tuyaos.launcher.ui.components.LeftSideColumn
import com.tuyaos.launcher.ui.components.MacNotificationStack
import com.tuyaos.launcher.ui.components.NotesOverlay
import com.tuyaos.launcher.ui.components.PdfViewerOverlay
import com.tuyaos.launcher.ui.components.SettingsOverlay
import com.tuyaos.launcher.ui.components.TextPreviewEditorOverlay
import com.tuyaos.launcher.ui.components.TopMenuBar
import com.tuyaos.launcher.ui.components.TuyaDialogActionButton
import com.tuyaos.launcher.ui.components.TuyaSketchDialog
import com.tuyaos.launcher.ui.theme.LocalTuyaPalette
import com.tuyaos.launcher.ui.theme.TuyaTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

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
    private lateinit var usbDriveRepo: UsbDriveRepository
    private lateinit var notesRepo: NotesRepository
    private lateinit var settingsBackup: SettingsBackup
    private lateinit var lockController: ScreenLockController
    private lateinit var updateRepo: UpdateRepository

    private val frameMetricsListener = Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
        val drawNs = metrics.getMetric(FrameMetrics.DRAW_DURATION)
        val syncNs = metrics.getMetric(FrameMetrics.SYNC_DURATION)
        val cmdNs = metrics.getMetric(FrameMetrics.COMMAND_ISSUE_DURATION)
        val activeRenderNs = (drawNs + syncNs + cmdNs).coerceAtLeast(0L)
        if (activeRenderNs > 0L) {
            statsMonitor.reportFrameDurationMs(activeRenderNs / 1_000_000f)
        }
    }

    private var resumeTrigger by mutableIntStateOf(0)
    private var isResumed by mutableStateOf(false)
    private var usbEventTick by mutableIntStateOf(0)

    /** 系统挂载 / 卸载广播：U 盘插拔时立即触发一次刷新（轮询作为兜底） */
    private val mediaMountReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_MEDIA_MOUNTED,
                Intent.ACTION_MEDIA_UNMOUNTED,
                Intent.ACTION_MEDIA_EJECT,
                Intent.ACTION_MEDIA_REMOVED,
                Intent.ACTION_MEDIA_BAD_REMOVAL -> usbEventTick++
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableImmersiveDesktopMode()

        val settings = TuyaApp.instance.settings
        appRepo = AppRepository(this)
        tombstoneRepo = TombstoneRepository(this)
        usbDriveRepo = UsbDriveRepository(this)
        desktopRepo = DesktopRepository(this, settings, usbDriveRepo)
        wallpaperRepo = WallpaperRepository(this, settings)
        statsMonitor = SystemStatsMonitor(this)
        permissionManager = PermissionManager(this)
        lockController = ScreenLockController(this)
        updateRepo = UpdateRepository(this, UpdateRepository.URL_P26)
        notesRepo = NotesRepository(this)
        settingsBackup = SettingsBackup(this, settings, notesRepo, desktopRepo)

        window.addOnFrameMetricsAvailableListener(frameMetricsListener, Handler(Looper.getMainLooper()))

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_MEDIA_MOUNTED)
            addAction(Intent.ACTION_MEDIA_UNMOUNTED)
            addAction(Intent.ACTION_MEDIA_EJECT)
            addAction(Intent.ACTION_MEDIA_REMOVED)
            addAction(Intent.ACTION_MEDIA_BAD_REMOVAL)
            addDataScheme("file")
        }
        runCatching { registerReceiver(mediaMountReceiver, filter) }

        setContent {
            TuyaDesktopRoot(
                appRepo = appRepo,
                tombstoneRepo = tombstoneRepo,
                desktopRepo = desktopRepo,
                wallpaperRepo = wallpaperRepo,
                statsMonitor = statsMonitor,
                permissionManager = permissionManager,
                usbDriveRepo = usbDriveRepo,
                notesRepo = notesRepo,
                settingsBackup = settingsBackup,
                lockController = lockController,
                updateRepo = updateRepo,
                resumeTick = resumeTrigger,
                resumed = isResumed,
                usbEventTick = usbEventTick
            )
        }
    }

    override fun onResume() {
        super.onResume()
        enableImmersiveDesktopMode()
        isResumed = true
        resumeTrigger++
    }

    override fun onPause() {
        isResumed = false
        super.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) enableImmersiveDesktopMode()
    }

    override fun onDestroy() {
        runCatching { window.removeOnFrameMetricsAvailableListener(frameMetricsListener) }
        runCatching { unregisterReceiver(mediaMountReceiver) }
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
    usbDriveRepo: UsbDriveRepository,
    notesRepo: NotesRepository,
    settingsBackup: SettingsBackup,
    lockController: ScreenLockController,
    updateRepo: UpdateRepository,
    resumeTick: Int,
    resumed: Boolean,
    usbEventTick: Int
) {
    val settings = TuyaApp.instance.settings
    val config by settings.config.collectAsState()
    val installedApps by appRepo.apps.collectAsState()
    val recentEntries by tombstoneRepo.entries.collectAsState()
    val desktopItems by desktopRepo.items.collectAsState()
    val drives by usbDriveRepo.drives.collectAsState()
    val hasAllFiles by desktopRepo.hasAllFilesAccessFlow.collectAsState()
    val mergedLegacy by desktopRepo.mergedLegacyCount.collectAsState()
    val notifications by TuyaNotificationBus.notifications.collectAsState()

    val scope = rememberCoroutineScope()
    var activeOverlay by remember { mutableStateOf(ActiveOverlay.NONE) }
    var finderTargetPath by remember { mutableStateOf(desktopRepo.getDesktopRootDir().absolutePath) }
    var finderAddToDesktopMode by remember { mutableStateOf(false) }
    var previewEditorFile by remember { mutableStateOf<File?>(null) }
    var pdfFile by remember { mutableStateOf<File?>(null) }
    var imageFile by remember { mutableStateOf<File?>(null) }
    var notesOpen by remember { mutableStateOf(false) }
    var notificationCenterOpen by remember { mutableStateOf(false) }
    var permissionSummary by remember { mutableStateOf(permissionManager.inspect()) }
    var pendingApk by remember { mutableStateOf<File?>(null) }
    var showApkPermissionDialog by remember { mutableStateOf(false) }
    var updateState by remember { mutableStateOf<UpdateUiState>(UpdateUiState.Idle) }
    var backupStatus by remember { mutableStateOf<String?>(null) }
    var toast by remember { mutableStateOf<String?>(null) }

    val builtInApps = remember {
        listOf(BuiltInApp(id = "notes", label = "备忘录", iconRes = R.drawable.ic_tuya_notes))
    }

    // 自定义壁纸图片选择器
    val wallpaperPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch { wallpaperRepo.importWallpaperFromUri(uri) }
        }
    }

    // 备份导入选择器
    val backupPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val result = settingsBackup.importFrom(uri)
                backupStatus = if (result.ok) "导入成功：${result.message}" else result.message
                permissionSummary = permissionManager.inspect()
            }
        }
    }

    fun showToast(message: String) {
        toast = message
    }

    fun checkUpdate() {
        if (updateState is UpdateUiState.Checking || updateState is UpdateUiState.Downloading) return
        updateState = UpdateUiState.Checking
        scope.launch {
            updateRepo.check()
                .onSuccess { info ->
                    updateState = if (info == null) UpdateUiState.UpToDate else UpdateUiState.Available(info)
                }
                .onFailure { err ->
                    updateState = UpdateUiState.Failed(err.message ?: "检查失败，请检查网络")
                }
        }
    }

    fun downloadUpdate() {
        val info = (updateState as? UpdateUiState.Available)?.info ?: return
        updateState = UpdateUiState.Downloading(0)
        scope.launch {
            updateRepo.download(info) { percent ->
                updateState = UpdateUiState.Downloading(percent)
            }
                .onSuccess { file -> updateState = UpdateUiState.Ready(file, info) }
                .onFailure { err -> updateState = UpdateUiState.Failed(err.message ?: "下载失败，请重试") }
        }
    }

    fun installUpdate() {
        val ready = updateState as? UpdateUiState.Ready ?: return
        if (!permissionManager.canRequestPackageInstalls()) {
            showToast("请先允许涂鸦OS 安装应用，再回来点「立即安装」")
            permissionManager.openSettingFor(PermissionManager.ID_INSTALL_APK)
            return
        }
        if (!permissionManager.installApk(ready.file)) showToast("无法调起系统安装器")
    }

    fun installApk(target: File) {
        if (permissionManager.canRequestPackageInstalls()) {
            if (!permissionManager.installApk(target)) showToast("无法调起系统安装器")
        } else {
            pendingApk = target
            permissionSummary = permissionManager.inspect()
            showApkPermissionDialog = true
        }
    }

    /** 桌面 / 访达点按文件的统一分流入口 */
    fun openFile(target: File) {
        when (FileTypes.kindOf(target)) {
            FileKind.FOLDER -> {
                finderTargetPath = target.absolutePath
                finderAddToDesktopMode = false
                activeOverlay = ActiveOverlay.FINDER
            }
            FileKind.TEXT -> if (FileTypes.isEditableTextFile(target)) {
                previewEditorFile = target
            } else {
                desktopRepo.openFileWithSystem(target)
            }
            FileKind.PDF -> pdfFile = target
            FileKind.IMAGE -> imageFile = target
            FileKind.APK -> installApk(target)
            FileKind.OTHER -> desktopRepo.openFileWithSystem(target)
        }
    }

    fun launchApp(packageName: String) {
        // APP 竖屏：名单里的应用由帘幕页相邻拉起，进入左右分屏的竖长条窗口（Android 12L+，无需权限）
        if (packageName in config.portraitSplitPackages && appRepo.startCurtainFor(packageName, config.portraitSplitSide)) {
            tombstoneRepo.recordLaunch(packageName)
            return
        }
        if (appRepo.launchApp(packageName)) {
            tombstoneRepo.recordLaunch(packageName)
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
        usbDriveRepo.refresh()
        desktopRepo.refresh()
        tombstoneRepo.refresh(appRepo.apps.value.map { it.packageName }.toSet())
    }

    LaunchedEffect(resumeTick) {
        permissionSummary = permissionManager.inspect()
        usbDriveRepo.refresh()
        desktopRepo.refresh()
        tombstoneRepo.refresh(appRepo.apps.value.map { it.packageName }.toSet())
        // 从系统「允许安装未知应用」页回来：若已授权且之前有等待安装的 APK，直接继续安装
        val waiting = pendingApk
        if (waiting != null) {
            pendingApk = null
            if (permissionManager.canRequestPackageInstalls()) {
                permissionManager.installApk(waiting)
            }
        }
    }

    // U 盘即插即用：桌面可见时每 1.5 秒轮询一次挂载卷；系统挂载广播到来时立即再刷一次
    LaunchedEffect(resumed, usbEventTick) {
        if (!resumed) return@LaunchedEffect
        while (true) {
            val changed = usbDriveRepo.refresh()
            if (changed) desktopRepo.refresh()
            delay(1500L)
        }
    }

    // 左侧最近访问栏实时刷新：每 2 秒同步最新使用记录
    LaunchedEffect(resumed) {
        while (resumed) {
            delay(2000L)
            tombstoneRepo.refresh(appRepo.apps.value.map { it.packageName }.toSet())
        }
    }

    LaunchedEffect(resumed) {
        while (resumed) {
            statsMonitor.sample()
            delay(1200L)
        }
    }

    val appMap = remember(installedApps) { installedApps.associateBy { it.packageName } }
    val dockApps = remember(config.dockPackages, appMap) {
        config.dockPackages.mapNotNull { appMap[it] }
    }


    BackHandler(enabled = true) {
        when {
            imageFile != null -> imageFile = null
            pdfFile != null -> pdfFile = null
            previewEditorFile != null -> previewEditorFile = null
            notesOpen -> notesOpen = false
            notificationCenterOpen -> notificationCenterOpen = false
            activeOverlay != ActiveOverlay.NONE -> activeOverlay = ActiveOverlay.NONE
        }
    }

    TuyaTheme(darkTheme = config.darkTheme) {
        Box(modifier = Modifier.fillMaxSize()) {
            // 1. 壁纸底图
            DesktopWallpaper(activeWallpaperId = config.activeWallpaperId, modifier = Modifier.fillMaxSize())

            // 2. 桌面三栏结构：左侧「工作生活 + 最近访问」 | 中间「文件桌面」 | 右侧「Dock」
            Column(modifier = Modifier.fillMaxSize()) {
                TopMenuBar(
                    statsFlow = statsMonitor.stats,
                    permissionSummary = permissionSummary,
                    unreadNotificationCount = notifications.size,
                    showPerfMonitor = config.showPerfMonitor,
                    showLockBar = config.showLockBar,
                    // 还没启用设备管理器时，双击直接跳到系统的启用页（不再多弹一层说明弹窗）
                    onLockScreen = {
                        if (!lockController.lockNow()) lockController.requestAdmin()
                    },
                    onRefreshDesktop = {
                        scope.launch {
                            appRepo.refresh()
                            usbDriveRepo.refresh()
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
                    LeftSideColumn(
                        builtInApps = builtInApps,
                        recentEntries = recentEntries,
                        appLookup = { appMap[it] },
                        onOpenBuiltIn = { app ->
                            if (app.id == "notes") notesOpen = true
                        },
                        onLaunchApp = { launchApp(it) },
                        onDismissEntry = { tombstoneRepo.dismiss(it) },
                        onOpenAppInfo = { permissionManager.openAppDetails(it) },
                        onClearAll = { tombstoneRepo.clearAll() }
                    )

                    DesktopCanvas(
                        items = desktopItems,
                        showStorageHint = !hasAllFiles,
                        onRequestFilePermission = {
                            permissionManager.openSettingFor(PermissionManager.ID_ALL_FILES)
                        },
                        onOpenFolder = { path ->
                            finderTargetPath = path
                            finderAddToDesktopMode = false
                            activeOverlay = ActiveOverlay.FINDER
                        },
                        onOpenFile = { item -> openFile(File(item.path)) },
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
                            scope.launch {
                                if (!desktopRepo.renameItem(item, newName)) showToast("重命名失败：可能有重名")
                            }
                        },
                        onRemoveItem = { item, deleteReal ->
                            scope.launch {
                                if (!desktopRepo.removeItem(item, deleteReal)) {
                                    showToast("删除失败，请检查文件权限")
                                }
                            }
                        },
                        onMoveItem = { from, to ->
                            desktopRepo.moveItemOrder(from, to)
                        },
                        modifier = Modifier.weight(1f)
                    )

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

            // 3. 右上角通知横幅 & 通知中心（位于右侧 Dock 内侧、顶条正下方）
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
                        drives = drives,
                        addToDesktopMode = finderAddToDesktopMode,
                        onRequestFilePermission = {
                            permissionManager.openSettingFor(PermissionManager.ID_ALL_FILES)
                        },
                        onOpenTextPreview = { file -> previewEditorFile = file },
                        onOpenPdf = { file -> pdfFile = file },
                        onOpenImage = { file -> imageFile = file },
                        onInstallApk = { file -> installApk(file) },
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
                        apps = installedApps,
                        desktopPath = desktopRepo.getDesktopRootDir().absolutePath,
                        permissionSummary = permissionSummary,
                        backupStatus = backupStatus,
                        updateState = updateState,
                        onCheckUpdate = { checkUpdate() },
                        onDownloadUpdate = { downloadUpdate() },
                        onInstallUpdate = { installUpdate() },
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
                        onExportBackup = {
                            scope.launch {
                                val result = settingsBackup.export()
                                backupStatus = if (result.ok) {
                                    "备份已导出：${result.message}"
                                } else {
                                    "导出失败：${result.message}"
                                }
                            }
                        },
                        onImportBackup = {
                            backupPicker.launch(arrayOf("application/json", "text/*", "application/octet-stream"))
                        },
                        onClose = {
                            activeOverlay = ActiveOverlay.NONE
                            // 离开设置就重置更新状态：避免下次进来还停在「下载完成 / 发现新版本」的旧画面
                            updateState = UpdateUiState.Idle
                        }
                    )
                }

                ActiveOverlay.NONE -> Unit
            }

            // 5. 非全屏浮窗（可盖在桌面或访达上方）：备忘录 / 文本预览批注 / PDF 浏览 / 图片浏览
            if (notesOpen) {
                NotesOverlay(
                    repo = notesRepo,
                    onClose = { notesOpen = false }
                )
            }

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

            pdfFile?.let { file ->
                PdfViewerOverlay(
                    file = file,
                    onOpenWithSystem = { f -> desktopRepo.openFileWithSystem(f) },
                    onClose = { pdfFile = null }
                )
            }

            imageFile?.let { file ->
                ImageViewerOverlay(
                    file = file,
                    onOpenWithSystem = { f -> desktopRepo.openFileWithSystem(f) },
                    onClose = { imageFile = null }
                )
            }

            // 6. 轻提示
            toast?.let { message ->
                TuyaToast(message)
                LaunchedEffect(message) {
                    delay(2000L)
                    toast = null
                }
            }

            // 7. 更新接口提示：拿到全盘权限后自动把旧桌面文件并入规范目录
            if (mergedLegacy > 0) {
                val canonicalPath = desktopRepo.getCanonicalRootDir().absolutePath
                TuyaSketchDialog(
                    title = "桌面文件已归并",
                    onDismiss = { desktopRepo.mergedLegacyCount.value = 0 },
                    actions = {
                        TuyaDialogActionButton("知道了", filled = true, onClick = {
                            desktopRepo.mergedLegacyCount.value = 0
                        })
                    }
                ) {
                    Text(
                        text = "已把 $mergedLegacy 个旧位置的桌面文件迁移到 $canonicalPath，一个都没少。",
                        color = LocalTuyaPalette.current.inkPrimary,
                        fontSize = 12.sp,
                        lineHeight = 17.sp
                    )
                }
            }

            // 8. 安装 APK 前的权限引导
            if (showApkPermissionDialog) {
                val palette = LocalTuyaPalette.current
                TuyaSketchDialog(
                    title = "需要开启「允许安装应用」",
                    onDismiss = {
                        showApkPermissionDialog = false
                        pendingApk = null
                    },
                    actions = {
                        TuyaDialogActionButton("取消", onClick = {
                            showApkPermissionDialog = false
                            pendingApk = null
                        })
                        Spacer(Modifier.width(6.dp))
                        TuyaDialogActionButton(
                            text = "去开启",
                            accent = palette.accentCobalt,
                            filled = true,
                            onClick = {
                                showApkPermissionDialog = false
                                permissionManager.openSettingFor(PermissionManager.ID_INSTALL_APK)
                            }
                        )
                    }
                ) {
                    Text(
                        text = "在访达或桌面直接安装 APK，需要先在系统设置里允许涂鸦OS「安装未知应用」。开启后回来会自动继续安装。",
                        color = palette.inkPrimary,
                        fontSize = 12.sp,
                        lineHeight = 17.sp
                    )
                }
            }
        }
    }
}

/** 桌面底部居中的轻提示（涂鸦纸片风） */
@Composable
private fun TuyaToast(message: String) {
    val palette = LocalTuyaPalette.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(bottom = 64.dp),
        contentAlignment = Alignment.BottomCenter
    ) {
        Surface(
            color = palette.inkPrimary,
            shape = androidx.compose.foundation.shape.RoundedCornerShape(10.dp),
            shadowElevation = 6.dp
        ) {
            Text(
                text = message,
                color = palette.paperBg,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
            )
        }
    }
}
