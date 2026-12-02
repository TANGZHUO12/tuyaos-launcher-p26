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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tuyaos.launcher.R
import com.tuyaos.launcher.data.TuyaConfig
import com.tuyaos.launcher.data.WallpaperRepository
import com.tuyaos.launcher.permissions.PermissionManager
import com.tuyaos.launcher.permissions.PermissionSummary
import com.tuyaos.launcher.ui.theme.LocalTuyaPalette
import java.io.File
import kotlin.math.roundToInt

private enum class SettingsTab(val label: String) {
    TOUCHPAD("触控与交互"),
    WALLPAPER("壁纸与外观"),
    PERMISSIONS("权限与系统")
}

/**
 * 涂鸦OS 统一分类设置面板（由顶条「设置」打开）：
 * - Tab 1 触控与交互：光标速度、左右边缘竖滑、滚动正反、实时分区图、双击空格
 * - Tab 2 壁纸与外观：浅/暗涂鸦内置壁纸 + 用户自己添加/切换/删除自定义壁纸 + Dock 上限
 * - Tab 3 权限与系统：全部权限状态与一键授权、冲突服务提醒、一键切原生桌面
 */
@Composable
fun SettingsOverlay(
    config: TuyaConfig,
    desktopPath: String,
    permissionSummary: PermissionSummary,
    onUpdateConfig: ((TuyaConfig) -> TuyaConfig) -> Unit,
    onPickCustomWallpaper: () -> Unit,
    onDeleteCustomWallpaper: (String) -> Unit,
    onOpenPermissionSetting: (String) -> Unit,
    onRefreshPermissions: () -> Unit,
    onSwitchStockLauncher: () -> Unit,
    onOpenDefaultHomeSettings: () -> Unit,
    onClose: () -> Unit
) {
    val palette = LocalTuyaPalette.current
    var activeTab by remember { mutableStateOf(SettingsTab.TOUCHPAD) }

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

                // 3 分类切换条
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
                        SettingsTab.TOUCHPAD -> TouchpadSettingsTab(
                            config = config,
                            onUpdateConfig = onUpdateConfig
                        )

                        SettingsTab.WALLPAPER -> WallpaperSettingsTab(
                            config = config,
                            onUpdateConfig = onUpdateConfig,
                            onPickCustomWallpaper = onPickCustomWallpaper,
                            onDeleteCustomWallpaper = onDeleteCustomWallpaper
                        )

                        SettingsTab.PERMISSIONS -> PermissionsAndSystemTab(
                            config = config,
                            desktopPath = desktopPath,
                            summary = permissionSummary,
                            onUpdateConfig = onUpdateConfig,
                            onOpenPermissionSetting = onOpenPermissionSetting,
                            onRefreshPermissions = onRefreshPermissions,
                            onSwitchStockLauncher = onSwitchStockLauncher,
                            onOpenDefaultHomeSettings = onOpenDefaultHomeSettings
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TouchpadSettingsTab(
    config: TuyaConfig,
    onUpdateConfig: ((TuyaConfig) -> TuyaConfig) -> Unit
) {
    val palette = LocalTuyaPalette.current

    // 系统键盘模式是触控板能否驱动光标的前提。该开关属于固件，由用户自己在系统设置里切换，这里只做说明。
    Surface(
        color = palette.accentMustard.copy(alpha = 0.18f),
        shape = RoundedCornerShape(13.dp),
        border = BorderStroke(1.2.dp, palette.accentMustard)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(11.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = "让触控键盘能移动光标",
                color = palette.inkPrimary,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.ExtraBold
            )
            Text(
                text = "触控键盘默认是「键盘模式」，只能像方向键一样一格一格移动光标。要顺滑移动，需要切到「鼠标模式」。",
                color = palette.inkPrimary,
                fontSize = 10.5.sp,
                lineHeight = 14.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = "开启方法：打开系统「设置」→「键盘功能切换」→「键盘模式」，选择「鼠标模式」。" +
                    "该开关属于系统固件，涂鸦OS 无法代替切换。",
                color = palette.inkSecondary,
                fontSize = 10.sp,
                lineHeight = 14.sp
            )
        }
    }

    SettingSectionCard("黑莓触控板 & 光标") {
        // 简洁明了的手势对照，与鼠标模式实际行为 100% 一致
        Text(
            text = "单指滑动=移光标 · 单指双击=点击 · 双指轻点=长按 · 双指滑动=中央安全区滑页 · 双指捏合=缩放",
            color = palette.inkSecondary,
            fontSize = 9.5.sp,
            lineHeight = 13.sp
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("箭头移动速度", color = palette.inkPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Text(
                text = String.format("%.1fx", config.pointerSpeed),
                color = palette.accentCobalt,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold
            )
        }
        Slider(
            value = config.pointerSpeed,
            onValueChange = { v -> onUpdateConfig { it.copy(pointerSpeed = v) } },
            valueRange = 0.6f..6f,
            colors = SliderDefaults.colors(
                thumbColor = palette.accentCobalt,
                activeTrackColor = palette.accentCobalt
            )
        )

        // 纵向补偿：P26 键盘是扁长形，上下滑同样的物理距离光标只走左右滑的 28%
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("上下滑动灵敏度", color = palette.inkPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Text(
                text = String.format("%.1fx", config.verticalGain),
                color = palette.accentMint,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold
            )
        }
        Slider(
            value = config.verticalGain,
            onValueChange = { v -> onUpdateConfig { it.copy(verticalGain = v) } },
            valueRange = 0.5f..6f,
            colors = SliderDefaults.colors(
                thumbColor = palette.accentMint,
                activeTrackColor = palette.accentMint
            )
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End
        ) {
            SmallGraffitiChip("恢复基准 (2.5 / 0.7)", palette.accentMustard) {
                onUpdateConfig { it.copy(pointerSpeed = 2.5f, verticalGain = 0.7f) }
            }
        }

        // 重要：P26 触控键盘的正确使用方式
        Surface(
            color = palette.accentCoral.copy(alpha = 0.10f),
            shape = RoundedCornerShape(10.dp),
            border = BorderStroke(1.dp, palette.accentCoral.copy(alpha = 0.6f))
        ) {
            Text(
                text = "注意：在键盘上滑动时要很轻地触摸。用力压键帽会被系统判定为按键，容易造成光标不灵敏、卡顿或跑偏。",
                color = palette.accentCoral,
                fontSize = 10.5.sp,
                lineHeight = 14.5.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
            )
        }

        SettingToggleRow(
            title = "两指上下滑页：${if (config.verticalNaturalScroll) "自然方向 (macOS)" else "传统方向"}",
            checked = config.verticalNaturalScroll,
            onCheckedChange = { v -> onUpdateConfig { it.copy(verticalNaturalScroll = v) } }
        )
        SettingToggleRow(
            title = "两指左右滑页：${if (config.horizontalNaturalScroll) "自然方向 (macOS)" else "传统方向"}",
            checked = config.horizontalNaturalScroll,
            onCheckedChange = { v -> onUpdateConfig { it.copy(horizontalNaturalScroll = v) } }
        )
        SettingToggleRow(
            title = "覆盖原生触控键盘（关闭即恢复原生固件）",
            checked = config.touchpadEngineEnabled,
            onCheckedChange = { v -> onUpdateConfig { it.copy(touchpadEngineEnabled = v) } }
        )
        SettingToggleRow(
            title = "显示涂鸦手绘箭头光标",
            checked = config.showVirtualCursor,
            onCheckedChange = { v -> onUpdateConfig { it.copy(showVirtualCursor = v) } }
        )

        // 涂鸦光标样式 A / B 二选一
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            CursorStyleCard(
                label = "涂鸦光标 A · 暖黄喷绘",
                resId = R.drawable.ic_tuya_cursor_a,
                selected = config.cursorStyle == "graffiti_a",
                modifier = Modifier.weight(1f),
                onClick = { onUpdateConfig { it.copy(cursorStyle = "graffiti_a") } }
            )
            CursorStyleCard(
                label = "涂鸦光标 B · 钴蓝错影",
                resId = R.drawable.ic_tuya_cursor_b,
                selected = config.cursorStyle != "graffiti_a",
                modifier = Modifier.weight(1f),
                onClick = { onUpdateConfig { it.copy(cursorStyle = "graffiti_b") } }
            )
        }
    }

    SettingSectionCard("双击空格退出全屏 App") {
        SettingToggleRow(
            title = "双击空格返回涂鸦OS桌面",
            checked = config.doubleSpaceEnabled,
            onCheckedChange = { v -> onUpdateConfig { it.copy(doubleSpaceEnabled = v) } }
        )
        SettingToggleRow(
            title = "打字输入框内暂停双击空格",
            checked = config.doubleSpaceIgnoreInTextInput,
            onCheckedChange = { v -> onUpdateConfig { it.copy(doubleSpaceIgnoreInTextInput = v) } }
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("双击判定间隔", color = palette.inkPrimary, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
            Text("${config.doubleSpaceWindowMs} ms", color = palette.accentMint, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
        }
        Slider(
            value = config.doubleSpaceWindowMs.toFloat(),
            onValueChange = { v -> onUpdateConfig { it.copy(doubleSpaceWindowMs = v.roundToInt().toLong()) } },
            valueRange = 180f..480f,
            colors = SliderDefaults.colors(
                thumbColor = palette.accentMint,
                activeTrackColor = palette.accentMint
            )
        )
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
                listOf(4, 5, 6).forEach { cnt ->
                    SegmentPill("$cnt 个", config.dockMaxUserApps == cnt) {
                        onUpdateConfig { it.copy(dockMaxUserApps = cnt) }
                    }
                }
            }
        }
    }
}

@Composable
private fun PermissionsAndSystemTab(
    config: TuyaConfig,
    desktopPath: String,
    summary: PermissionSummary,
    onUpdateConfig: ((TuyaConfig) -> TuyaConfig) -> Unit,
    onOpenPermissionSetting: (String) -> Unit,
    onRefreshPermissions: () -> Unit,
    onSwitchStockLauncher: () -> Unit,
    onOpenDefaultHomeSettings: () -> Unit
) {
    val palette = LocalTuyaPalette.current

    SettingSectionCard("系统权限状态") {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("全部权限一键直达对应系统页", color = palette.inkSecondary, fontSize = 10.sp)
            SmallGraffitiChip("刷新状态", palette.accentCobalt, onRefreshPermissions)
        }

        if (summary.conflictingAccessibilityServices.isNotEmpty()) {
            Surface(
                color = palette.accentMustard.copy(alpha = 0.18f),
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, palette.accentMustard)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(9.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("检测到其他辅助服务开启", color = palette.inkPrimary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Text(
                            summary.conflictingAccessibilityServices.joinToString(", ") { it.substringBefore('/') },
                            color = palette.inkSecondary,
                            fontSize = 9.5.sp
                        )
                    }
                    SmallGraffitiChip("去管理", palette.accentCoral) {
                        onOpenPermissionSetting(PermissionManager.ID_ACCESSIBILITY)
                    }
                }
            }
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

    SettingSectionCard("桌面目录与原生启动器") {
        Text(
            text = "桌面目录：$desktopPath",
            color = palette.inkSecondary,
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace
        )
        SettingToggleRow(
            title = "触控事件诊断日志 (Logcat: TuyaInput)",
            checked = config.touchpadDebugLog,
            onCheckedChange = { v -> onUpdateConfig { it.copy(touchpadDebugLog = v) } }
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SmallGraffitiChip("切回原生安卓桌面", palette.accentCoral, onSwitchStockLauncher)
            SmallGraffitiChip("更改默认主屏幕", palette.accentCobalt, onOpenDefaultHomeSettings)
        }
    }
}

@Composable
private fun CursorStyleCard(
    label: String,
    resId: Int,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val palette = LocalTuyaPalette.current
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) palette.accentCobalt.copy(alpha = 0.14f) else palette.surfaceCard)
            .border(
                width = if (selected) 1.8.dp else 1.dp,
                color = if (selected) palette.accentCobalt else palette.divider,
                shape = RoundedCornerShape(10.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Image(
            painter = painterResource(resId),
            contentDescription = label,
            modifier = Modifier.size(26.dp)
        )
        Text(
            text = label,
            color = palette.inkPrimary,
            fontSize = 10.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
        )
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
