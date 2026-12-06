package com.tuyaos.launcher.ui.components

import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tuyaos.launcher.BuildConfig
import com.tuyaos.launcher.R
import com.tuyaos.launcher.data.InstalledApp
import com.tuyaos.launcher.data.TuyaConfig
import com.tuyaos.launcher.data.UpdateUiState
import com.tuyaos.launcher.data.WallpaperRepository
import com.tuyaos.launcher.permissions.PermissionManager
import com.tuyaos.launcher.permissions.PermissionSummary
import com.tuyaos.launcher.ui.components.CurtainPresets
import com.tuyaos.launcher.ui.theme.LocalTuyaPalette
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class SettingsTab(val label: String) {
    WALLPAPER("壁纸与外观"),
    PORTRAIT("APP 竖屏"),
    PERMISSIONS("权限与系统")
}

/**
 * 涂鸦OS 统一分类设置面板（由顶条「设置」打开，纯触屏版）：
 * - Tab 1 壁纸与外观：浅/暗涂鸦内置壁纸 + 用户自己添加/切换/删除自定义壁纸 + 深色配色 + Dock 上限
 * - Tab 2 APP 竖屏：选择哪些应用以左右分屏的竖长条窗口打开、应用在左还是在右、分屏另一侧显示哪张帘幕壁纸
 * - Tab 3 权限与系统：全部权限状态与一键授权、APK 安装开关、桌面目录、切回原生桌面、备份与更新说明，末尾是版本号
 */
@Composable
fun SettingsOverlay(
    config: TuyaConfig,
    apps: List<InstalledApp>,
    desktopPath: String,
    permissionSummary: PermissionSummary,
    backupStatus: String?,
    updateState: UpdateUiState,
    onCheckUpdate: () -> Unit,
    onDownloadUpdate: () -> Unit,
    onInstallUpdate: () -> Unit,
    onUpdateConfig: ((TuyaConfig) -> TuyaConfig) -> Unit,
    onPickCustomWallpaper: () -> Unit,
    onDeleteCustomWallpaper: (String) -> Unit,
    onOpenPermissionSetting: (String) -> Unit,
    onRefreshPermissions: () -> Unit,
    onSwitchStockLauncher: () -> Unit,
    onOpenDefaultHomeSettings: () -> Unit,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit,
    onClose: () -> Unit
) {
    val palette = LocalTuyaPalette.current
    var activeTab by remember { mutableStateOf(SettingsTab.WALLPAPER) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.inkPrimary.copy(alpha = 0.22f))
            .clickable(onClick = onClose)
            .padding(top = 42.dp, bottom = 14.dp, start = 18.dp, end = 18.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .clickable(enabled = false) {},
            color = palette.surfaceCard,
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.5.dp, palette.inkBorder.copy(alpha = 0.85f)),
            shadowElevation = 10.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // 标题与分类标签栏
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Image(
                            painter = painterResource(R.drawable.ic_tuya_settings),
                            contentDescription = null,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(Modifier.width(7.dp))
                        Text("设置", color = palette.inkPrimary, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold)
                    }
                    SmallGraffitiChip("关闭", palette.accentCoral, onClose)
                }

                // 2 分类切换条
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SettingsTab.entries.forEach { tab ->
                        val selected = activeTab == tab
                        val showDot = tab == SettingsTab.PERMISSIONS && permissionSummary.missingRequiredCount > 0
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (selected) palette.inkPrimary else palette.inkPrimary.copy(alpha = 0.06f))
                                .border(1.dp, if (selected) palette.inkPrimary else palette.divider, RoundedCornerShape(10.dp))
                                .clickable { activeTab = tab }
                                .padding(vertical = 7.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = tab.label,
                                    color = if (selected) palette.paperBg else palette.inkPrimary,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                if (showDot) {
                                    Box(Modifier.size(6.dp).clip(CircleShape).background(palette.accentCoral))
                                }
                            }
                        }
                    }
                }

                // 标签页内容区
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    when (activeTab) {
                        SettingsTab.WALLPAPER -> WallpaperSettingsTab(
                            config = config,
                            onUpdateConfig = onUpdateConfig,
                            onPickCustomWallpaper = onPickCustomWallpaper,
                            onDeleteCustomWallpaper = onDeleteCustomWallpaper
                        )

                        SettingsTab.PORTRAIT -> PortraitAppsTab(
                            config = config,
                            apps = apps,
                            onUpdateConfig = onUpdateConfig
                        )

                        SettingsTab.PERMISSIONS -> PermissionsAndSystemTab(
                            desktopPath = desktopPath,
                            summary = permissionSummary,
                            backupStatus = backupStatus,
                            updateState = updateState,
                            onCheckUpdate = onCheckUpdate,
                            onDownloadUpdate = onDownloadUpdate,
                            onInstallUpdate = onInstallUpdate,
                            onOpenPermissionSetting = onOpenPermissionSetting,
                            onRefreshPermissions = onRefreshPermissions,
                            onSwitchStockLauncher = onSwitchStockLauncher,
                            onOpenDefaultHomeSettings = onOpenDefaultHomeSettings,
                            onExportBackup = onExportBackup,
                            onImportBackup = onImportBackup
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WallpaperSettingsTab(
    config: TuyaConfig,
    onUpdateConfig: ((TuyaConfig) -> TuyaConfig) -> Unit,
    onPickCustomWallpaper: () -> Unit,
    onDeleteCustomWallpaper: (String) -> Unit
) {
    val palette = LocalTuyaPalette.current

    SettingSectionCard("桌面壁纸") {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("内置涂鸦壁纸 & 自定义壁纸", color = palette.inkSecondary, fontSize = 10.5.sp)
            SmallGraffitiChip("+ 添加本地壁纸", palette.accentCobalt, onPickCustomWallpaper)
        }

        Spacer(Modifier.height(4.dp))

        // 内置双壁纸卡片
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            WallpaperThumbCard(
                label = "浅色素纸涂鸦",
                selected = config.activeWallpaperId == WallpaperRepository.BUILTIN_LIGHT,
                modifier = Modifier.weight(1f),
                onClick = {
                    onUpdateConfig {
                        it.copy(
                            activeWallpaperId = WallpaperRepository.BUILTIN_LIGHT,
                            darkTheme = false
                        )
                    }
                }
            ) {
                Image(
                    painter = painterResource(R.drawable.wallpaper_light),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }

            WallpaperThumbCard(
                label = "暗调炭纸涂鸦",
                selected = config.activeWallpaperId == WallpaperRepository.BUILTIN_DARK,
                modifier = Modifier.weight(1f),
                onClick = {
                    onUpdateConfig {
                        it.copy(
                            activeWallpaperId = WallpaperRepository.BUILTIN_DARK,
                            darkTheme = true
                        )
                    }
                }
            ) {
                Image(
                    painter = painterResource(R.drawable.wallpaper_dark),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        // 用户自己添加的壁纸列表（每行 2 张）
        val validCustoms = config.customWallpapers.filter { File(it).exists() }
        if (validCustoms.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Text("我添加的壁纸 (${validCustoms.size})", color = palette.inkPrimary, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
            validCustoms.chunked(2).forEach { rowPaths ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    rowPaths.forEach { path ->
                        val id = "${WallpaperRepository.CUSTOM_PREFIX}$path"
                        val bmp = remember(path) {
                            runCatching { BitmapFactory.decodeFile(path)?.asImageBitmap() }.getOrNull()
                        }
                        Box(modifier = Modifier.weight(1f)) {
                            WallpaperThumbCard(
                                label = "自定义壁纸",
                                selected = config.activeWallpaperId == id,
                                modifier = Modifier.fillMaxWidth(),
                                onClick = {
                                    onUpdateConfig { it.copy(activeWallpaperId = id) }
                                }
                            ) {
                                if (bmp != null) {
                                    Image(
                                        bitmap = bmp,
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(6.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(palette.inkPrimary.copy(alpha = 0.78f))
                                    .clickable { onDeleteCustomWallpaper(path) }
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text("删除", color = palette.paperBg, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                    if (rowPaths.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }

    SettingSectionCard("界面外观与 Dock") {
        SettingToggleRow(
            title = "深色文字与栏条配色",
            checked = config.darkTheme,
            onCheckedChange = { v -> onUpdateConfig { it.copy(darkTheme = v) } }
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("右侧 Dock 常用应用上限", color = palette.inkPrimary, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                listOf(4, 5, 6, 7).forEach { cnt ->
                    SegmentPill("$cnt 个", config.dockMaxUserApps == cnt) {
                        onUpdateConfig { it.copy(dockMaxUserApps = cnt) }
                    }
                }
            }
        }
    }

    // 顶条显示：两个开关互斥（只能开一个，也可以都关）
    SettingSectionCard("顶条显示") {
        SettingToggleRow(
            title = "性能监控（CPU / GPU / 内存）",
            checked = config.showPerfMonitor,
            onCheckedChange = { v ->
                onUpdateConfig { it.copy(showPerfMonitor = v, showLockBar = if (v) false else it.showLockBar) }
            }
        )
        SettingToggleRow(
            title = "「轻触锁屏」（双击锁屏）",
            checked = config.showLockBar,
            onCheckedChange = { v ->
                onUpdateConfig { it.copy(showLockBar = v, showPerfMonitor = if (v) false else it.showPerfMonitor) }
            }
        )
        Text(
            text = "两个开关只能开一个。「轻触锁屏」需先在「权限与系统」里开启设备管理器，双击才锁屏。",
            color = palette.inkSecondary,
            fontSize = 10.sp,
            lineHeight = 14.sp
        )
    }
}

/**
 * 「APP 竖屏」页签：
 * - 名单里的应用从涂鸦OS 打开时，会和一张壁纸帘幕左右分屏，以竖长条窗口运行——
 *   方屏上微信小程序等只有在竖长条窗口里才会正常加载。整个机制不需要任何权限。
 * - 应用位置可选左 / 右；帘幕壁纸可跟随桌面，也可以选一套预置的涂鸦壁纸。
 */
@Composable
private fun PortraitAppsTab(
    config: TuyaConfig,
    apps: List<InstalledApp>,
    onUpdateConfig: ((TuyaConfig) -> TuyaConfig) -> Unit
) {
    val palette = LocalTuyaPalette.current
    val selected = config.portraitSplitPackages.toSet()

    SettingSectionCard("这是什么") {
        Text(
            text = "名单里的应用从涂鸦OS 打开时，会变成左右分屏的竖长条窗口，另一侧显示一张帘幕壁纸。" +
                "方屏上微信小程序等只有在竖长条窗口里才能正常加载，其它应用也可以按需加入。不需要任何权限。",
            color = palette.inkSecondary,
            fontSize = 10.sp,
            lineHeight = 14.sp
        )
    }

    SettingSectionCard("帘幕壁纸") {
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            item {
                CurtainThumb(
                    label = "跟随桌面",
                    selected = config.portraitCurtainPreset == CurtainPresets.FOLLOW_DESKTOP,
                    onClick = { onUpdateConfig { it.copy(portraitCurtainPreset = CurtainPresets.FOLLOW_DESKTOP) } }
                ) {
                    DesktopWallpaper(
                        activeWallpaperId = config.activeWallpaperId,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
            items(CurtainPresets.all, key = { it.id }) { preset ->
                CurtainThumb(
                    label = preset.label,
                    selected = config.portraitCurtainPreset == preset.id,
                    onClick = { onUpdateConfig { it.copy(portraitCurtainPreset = preset.id) } }
                ) {
                    Image(
                        painter = painterResource(preset.resId),
                        contentDescription = preset.label,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
    }

    SettingSectionCard("应用位置") {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("名单里的应用显示在", color = palette.inkPrimary, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SegmentPill("左侧", config.portraitSplitSide == com.tuyaos.launcher.split.CurtainActivity.SIDE_LEFT) {
                    onUpdateConfig { it.copy(portraitSplitSide = com.tuyaos.launcher.split.CurtainActivity.SIDE_LEFT) }
                }
                SegmentPill("右侧", config.portraitSplitSide == com.tuyaos.launcher.split.CurtainActivity.SIDE_RIGHT) {
                    onUpdateConfig { it.copy(portraitSplitSide = com.tuyaos.launcher.split.CurtainActivity.SIDE_RIGHT) }
                }
            }
        }
    }

    SettingSectionCard("要竖屏打开的应用") {
        Text(
            text = "点按应用加入 / 移出名单 · 已选 ${selected.size} 个",
            color = palette.inkSecondary,
            fontSize = 10.sp
        )
        LazyVerticalGrid(
            columns = GridCells.Fixed(5),
            modifier = Modifier
                .fillMaxWidth()
                .height(372.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(apps, key = { it.packageName }) { app ->
                val isSelected = app.packageName in selected
                val bg = palette.surfaceCard
                Column(
                    modifier = Modifier
                        .clip(RoundedCornerShape(11.dp))
                        .background(if (isSelected) palette.accentCobalt.copy(alpha = 0.16f) else bg)
                        .border(
                            width = if (isSelected) 1.8.dp else 1.dp,
                            color = if (isSelected) palette.accentCobalt else palette.divider,
                            shape = RoundedCornerShape(11.dp)
                        )
                        .clickable {
                            onUpdateConfig {
                                it.copy(
                                    portraitSplitPackages = if (isSelected) {
                                        it.portraitSplitPackages - app.packageName
                                    } else {
                                        it.portraitSplitPackages + app.packageName
                                    }
                                )
                            }
                        }
                        .padding(vertical = 7.dp, horizontal = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(modifier = Modifier.size(46.dp), contentAlignment = Alignment.Center) {
                        if (app.icon != null) {
                            Image(
                                bitmap = app.icon,
                                contentDescription = app.label,
                                modifier = Modifier
                                    .size(42.dp)
                                    .clip(RoundedCornerShape(10.dp))
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(42.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(palette.accentCobalt.copy(alpha = 0.2f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(app.label.take(1), color = palette.inkPrimary, fontWeight = FontWeight.Bold)
                            }
                        }
                        if (isSelected) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .size(17.dp)
                                    .clip(CircleShape)
                                    .background(palette.accentCobalt)
                                    .border(1.2.dp, palette.surfaceElevated, CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                        Text("✓", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                    }
                        }
                    }
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = app.label,
                        color = palette.inkPrimary,
                        fontSize = 10.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}

/** 帘幕壁纸预设缩略图（竖构图） */
@Composable
private fun CurtainThumb(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    preview: @Composable () -> Unit
) {
    val palette = LocalTuyaPalette.current
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(11.dp))
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(width = 52.dp, height = 92.dp)
                .clip(RoundedCornerShape(11.dp))
                .border(
                    width = if (selected) 2.2.dp else 1.dp,
                    color = if (selected) palette.accentCobalt else palette.divider,
                    shape = RoundedCornerShape(11.dp)
                )
        ) {
            preview()
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = label,
            color = if (selected) palette.accentCobalt else palette.inkPrimary,
            fontSize = 10.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
        )
    }
}

@Composable
private fun PermissionsAndSystemTab(
    desktopPath: String,
    summary: PermissionSummary,
    backupStatus: String?,
    updateState: UpdateUiState,
    onCheckUpdate: () -> Unit,
    onDownloadUpdate: () -> Unit,
    onInstallUpdate: () -> Unit,
    onOpenPermissionSetting: (String) -> Unit,
    onRefreshPermissions: () -> Unit,
    onSwitchStockLauncher: () -> Unit,
    onOpenDefaultHomeSettings: () -> Unit,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit
) {
    val palette = LocalTuyaPalette.current

    SettingSectionCard("系统权限状态") {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("点按任意一行直达对应系统页", color = palette.inkSecondary, fontSize = 10.sp)
            SmallGraffitiChip("刷新状态", palette.accentCobalt, onRefreshPermissions)
        }

        summary.items.forEach { item ->
            val statusColor = when {
                item.granted -> palette.accentMint
                item.required -> palette.accentCoral
                else -> palette.accentMustard
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(palette.surfaceCard)
                    .border(1.dp, palette.divider, RoundedCornerShape(10.dp))
                    .clickable { onOpenPermissionSetting(item.id) }
                    .padding(horizontal = 9.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(statusColor))
                Column(modifier = Modifier.weight(1f)) {
                    Text(item.title, color = palette.inkPrimary, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                    Text(item.subtitle, color = palette.inkSecondary, fontSize = 9.5.sp, lineHeight = 12.sp)
                }
                if (item.showAsSwitch) {
                    // 开关样式：状态就是系统权限状态，点它跳到系统页切换
                    Switch(
                        checked = item.granted,
                        onCheckedChange = { onOpenPermissionSetting(item.id) },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = palette.paperBg,
                            checkedTrackColor = palette.accentMint
                        )
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(7.dp))
                            .background(statusColor.copy(alpha = 0.16f))
                            .border(1.dp, statusColor.copy(alpha = 0.65f), RoundedCornerShape(7.dp))
                            .padding(horizontal = 7.dp, vertical = 3.dp)
                    ) {
                        Text(item.actionLabel, color = palette.inkPrimary, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }

    SettingSectionCard("桌面目录与原生启动器") {
        Text(
            text = "桌面目录：$desktopPath",
            color = palette.inkSecondary,
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SmallGraffitiChip("切回原生安卓桌面", palette.accentCoral, onSwitchStockLauncher)
            SmallGraffitiChip("更改默认主屏幕", palette.accentCobalt, onOpenDefaultHomeSettings)
        }
    }

    SettingSectionCard("更新与数据（覆盖更新不丢数据）") {
        Text(
            text = "覆盖安装新版本时：Dock、应用分组、壁纸、主题、桌面排序与备忘录都会自动保留，" +
                "桌面目录里的文件原样不动。卸载重装或换机前，建议先导出一份备份。",
            color = palette.inkSecondary,
            fontSize = 10.sp,
            lineHeight = 14.sp
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SmallGraffitiChip("导出备份", palette.accentCobalt, onExportBackup)
            SmallGraffitiChip("导入备份", palette.accentMustard, onImportBackup)
        }
        if (!backupStatus.isNullOrBlank()) {
            Text(
                text = backupStatus,
                color = palette.accentMint,
                fontSize = 10.sp,
                lineHeight = 14.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }

    // 检查更新（权限设置的最下面，版本号上方）
    UpdateCard(
        state = updateState,
        onCheck = onCheckUpdate,
        onDownload = onDownloadUpdate,
        onInstall = onInstallUpdate
    )

    // 版本号（权限设置的最末尾）
    val context = LocalContext.current
    val (versionName, versionCode, installedAt) = remember(context) {
        runCatching {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            Triple(
                info.versionName ?: BuildConfig.VERSION_NAME,
                info.longVersionCode,
                info.lastUpdateTime
            )
        }.getOrDefault(Triple(BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE.toLong(), 0L))
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = palette.surfaceElevated.copy(alpha = 0.68f),
        shape = RoundedCornerShape(13.dp),
        border = BorderStroke(1.dp, palette.divider)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            Image(
                painter = painterResource(R.drawable.ic_tuya_apps),
                contentDescription = null,
                modifier = Modifier.size(22.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text("涂鸦OS · P26", color = palette.inkPrimary, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                Text(
                    text = "版本 $versionName ($versionCode)" +
                        if (installedAt > 0L) " · ${SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date(installedAt))} 安装" else "",
                    color = palette.inkSecondary,
                    fontSize = 9.5.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
            TuyaInkDots()
        }
    }
}

@Composable
private fun WallpaperThumbCard(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    preview: @Composable () -> Unit
) {
    val palette = LocalTuyaPalette.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .border(
                width = if (selected) 2.2.dp else 1.dp,
                color = if (selected) palette.accentCobalt else palette.divider,
                shape = RoundedCornerShape(12.dp)
            )
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1.25f)
                .clip(RoundedCornerShape(topStart = 11.dp, topEnd = 11.dp))
        ) {
            preview()
            if (selected) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(palette.accentCobalt)
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text("使用中", color = palette.surfaceElevated, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.surfaceCard)
                .padding(vertical = 5.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(label, color = palette.inkPrimary, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun SettingSectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    val palette = LocalTuyaPalette.current
    Surface(
        color = palette.surfaceElevated.copy(alpha = 0.68f),
        shape = RoundedCornerShape(13.dp),
        border = BorderStroke(1.dp, palette.divider)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(11.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Text(title, color = palette.inkPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.ExtraBold)
            content()
        }
    }
}

@Composable
private fun SettingToggleRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val palette = LocalTuyaPalette.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = title,
            color = palette.inkPrimary,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f).padding(end = 8.dp)
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = palette.paperBg,
                checkedTrackColor = palette.accentMint
            )
        )
    }
}

@Composable
private fun SegmentPill(
    text: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val palette = LocalTuyaPalette.current
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) palette.inkPrimary else palette.inkPrimary.copy(alpha = 0.07f))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Text(
            text = text,
            color = if (selected) palette.paperBg else palette.inkPrimary,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

/**
 * 「检查更新」卡片：状态机全部在这里展示——
 * 未检查 / 检查中 / 已是最新 / 发现新版本（含更新说明）/ 下载中（进度）/ 下载完成待安装 / 失败可重试。
 */
@Composable
private fun UpdateCard(
    state: UpdateUiState,
    onCheck: () -> Unit,
    onDownload: () -> Unit,
    onInstall: () -> Unit
) {
    val palette = LocalTuyaPalette.current
    SettingSectionCard("检查更新") {
        when (state) {
            is UpdateUiState.Idle -> {
                UpdateRow(
                    text = "当前版本 v${BuildConfig.VERSION_NAME}",
                    actionLabel = "检查更新",
                    actionColor = palette.accentCobalt,
                    onAction = onCheck
                )
            }

            is UpdateUiState.Checking -> {
                Text("正在检查…", color = palette.inkSecondary, fontSize = 10.5.sp)
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth(),
                    color = palette.accentCobalt
                )
            }

            is UpdateUiState.UpToDate -> {
                UpdateRow(
                    text = "已是最新版本 v${BuildConfig.VERSION_NAME}",
                    actionLabel = "再检查一次",
                    actionColor = palette.accentCobalt,
                    onAction = onCheck
                )
            }

            is UpdateUiState.Available -> {
                Text(
                    text = "发现新版本 ${state.info.versionName}",
                    color = palette.accentMint,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold
                )
                if (state.info.changelog.isNotBlank()) {
                    Text(
                        text = state.info.changelog,
                        color = palette.inkSecondary,
                        fontSize = 10.sp,
                        lineHeight = 14.sp
                    )
                }
                UpdateRow(
                    text = "下载后覆盖安装，设置与桌面文件都会保留",
                    actionLabel = "下载更新",
                    actionColor = palette.accentCobalt,
                    onAction = onDownload
                )
            }

            is UpdateUiState.Downloading -> {
                Text(
                    text = "正在下载 ${state.percent}%",
                    color = palette.inkPrimary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold
                )
                LinearProgressIndicator(
                    progress = { state.percent / 100f },
                    modifier = Modifier.fillMaxWidth(),
                    color = palette.accentCobalt
                )
            }

            is UpdateUiState.Ready -> {
                UpdateRow(
                    text = "下载完成 ${state.info.versionName}",
                    actionLabel = "立即安装",
                    actionColor = palette.accentMint,
                    onAction = onInstall
                )
            }

            is UpdateUiState.Failed -> {
                Text(
                    text = state.message,
                    color = palette.accentCoral,
                    fontSize = 10.5.sp,
                    lineHeight = 14.sp
                )
                UpdateRow(
                    text = "可以稍后再试",
                    actionLabel = "重新检查",
                    actionColor = palette.accentCobalt,
                    onAction = onCheck
                )
            }
        }
    }
}

@Composable
private fun UpdateRow(
    text: String,
    actionLabel: String,
    actionColor: androidx.compose.ui.graphics.Color,
    onAction: () -> Unit
) {
    val palette = LocalTuyaPalette.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = text,
            color = palette.inkSecondary,
            fontSize = 10.5.sp,
            modifier = Modifier.weight(1f).padding(end = 8.dp)
        )
        SmallGraffitiChip(actionLabel, actionColor, onAction)
    }
}
