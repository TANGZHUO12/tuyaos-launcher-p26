package com.tuyaos.launcher.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tuyaos.launcher.data.SystemStats
import com.tuyaos.launcher.permissions.PermissionSummary
import com.tuyaos.launcher.ui.theme.LocalTuyaPalette
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun TopMenuBar(
    statsFlow: StateFlow<SystemStats>,
    permissionSummary: PermissionSummary,
    unreadNotificationCount: Int,
    showPerfMonitor: Boolean,
    showLockBar: Boolean,
    onLockScreen: () -> Unit,
    onRefreshDesktop: () -> Unit,
    onOpenSettings: () -> Unit,
    onToggleNotificationCenter: () -> Unit,
    onSwitchStockLauncher: () -> Unit,
    modifier: Modifier = Modifier
) {
    val stats by statsFlow.collectAsState()
    val palette = LocalTuyaPalette.current
    var statsExpanded by remember { mutableStateOf(false) }
    var timeText by remember { mutableStateOf(formatTime()) }
    var refreshFlash by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        while (true) {
            timeText = formatTime()
            delay(10_000L)
        }
    }

    LaunchedEffect(refreshFlash) {
        if (refreshFlash) {
            delay(700L)
            refreshFlash = false
        }
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .height(36.dp),
        color = palette.surfaceBar,
        border = BorderStroke(1.dp, palette.divider)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            // 左区：「涂鸦OS」（点击直接刷新桌面与应用）+ 「设置」（分门别类整合所有设置与权限）+ 「切原生」
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(7.dp))
                        .clickable {
                            refreshFlash = true
                            onRefreshDesktop()
                        }
                        .padding(horizontal = 5.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(1.5.dp)) {
                        Box(Modifier.size(4.5.dp).clip(CircleShape).background(palette.accentCoral))
                        Box(Modifier.size(4.5.dp).clip(CircleShape).background(palette.accentMustard))
                        Box(Modifier.size(4.5.dp).clip(CircleShape).background(palette.accentMint))
                        Box(Modifier.size(4.5.dp).clip(CircleShape).background(palette.accentCobalt))
                    }
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = if (refreshFlash) "已刷新" else "涂鸦OS",
                        color = if (refreshFlash) palette.accentMint else palette.inkPrimary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                }

                // 统一的「设置」按钮（整合触控、壁纸、权限与系统）
                val missing = permissionSummary.missingRequiredCount
                val dotColor = if (missing > 0) palette.accentCoral else palette.accentMint
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(palette.inkPrimary.copy(alpha = 0.07f))
                        .border(1.dp, palette.inkBorder.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
                        .clickable { onOpenSettings() }
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.5.dp)
                ) {
                    Box(Modifier.size(5.dp).clip(CircleShape).background(dotColor))
                    Text(
                        text = "设置",
                        color = palette.inkPrimary,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                // 明显的一键切回原生安卓桌面按钮
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(palette.inkPrimary.copy(alpha = 0.07f))
                        .border(1.dp, palette.inkBorder.copy(alpha = 0.42f), RoundedCornerShape(6.dp))
                        .clickable { onSwitchStockLauncher() }
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = "切原生",
                        color = palette.inkPrimary,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            // 中区：性能监控胶囊 / 「轻触锁屏」条（两者互斥，可在设置里切换）
            when {
                showPerfMonitor -> PerfMonitorBar(
                    stats = stats,
                    expanded = statsExpanded,
                    onExpand = { statsExpanded = true },
                    onDismiss = { statsExpanded = false }
                )

                showLockBar -> LockBar(onLockScreen = onLockScreen)
            }

            // 右区：4G/5G 信号 + Wi-Fi 图标 + 电池图标与百分比 + 时间与通知入口
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (stats.cellularLabel.isNotEmpty()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        SignalBarsIcon(
                            level = stats.cellularLevel,
                            activeColor = palette.inkPrimary,
                            inactiveColor = palette.inkSecondary.copy(alpha = 0.3f)
                        )
                        Text(
                            text = stats.cellularLabel,
                            color = palette.inkPrimary,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }

                if (stats.isWifiConnected) {
                    WifiMiniIcon(
                        level = stats.wifiLevel,
                        activeColor = palette.inkPrimary,
                        inactiveColor = palette.inkSecondary.copy(alpha = 0.28f)
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    BatteryMiniIcon(
                        percent = stats.batteryPercent,
                        isCharging = stats.isCharging,
                        inkColor = palette.inkPrimary,
                        fillColor = when {
                            stats.isCharging -> palette.accentMint
                            stats.batteryPercent <= 20 -> palette.accentCoral
                            else -> palette.inkPrimary
                        }
                    )
                    Text(
                        text = "${stats.batteryPercent}%",
                        color = palette.inkPrimary,
                        fontSize = 9.5.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold
                    )
                }

                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { onToggleNotificationCenter() }
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(
                        text = timeText,
                        color = palette.inkPrimary,
                        fontSize = 10.5.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold
                    )
                    if (unreadNotificationCount > 0) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(palette.accentCoral)
                        )
                    }
                }
            }
        }
    }
}

/**
 * 顶条性能监控胶囊：CPU / GPU / 内存实时占比，点按展开详情。可在设置 → 壁纸与外观 → 顶条显示里关闭。
 */
@Composable
private fun PerfMonitorBar(
    stats: SystemStats,
    expanded: Boolean,
    onExpand: () -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalTuyaPalette.current
    Box {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(7.dp))
                .background(palette.inkPrimary.copy(alpha = 0.055f))
                .border(1.dp, palette.divider, RoundedCornerShape(7.dp))
                .clickable(onClick = onExpand)
                .padding(horizontal = 7.dp, vertical = 2.5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            MetricPill("C", "${stats.cpuPercent}%", palette.accentCobalt)
            MetricPill("G", "${stats.gpuPercent}%", palette.accentMint)
            MetricPill("M", "${stats.ramPercent}%", palette.accentCoral)
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = onDismiss,
            modifier = Modifier.background(palette.surfaceCard)
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text("P26 实时性能 (MT6789 / Mali-G57)", color = palette.inkPrimary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Text("CPU：${stats.cpuPercent}%", color = palette.accentCobalt, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                Text("GPU：${stats.gpuPercent}%", color = palette.accentMint, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                Text(
                    String.format("RAM：%.1f / %.1f GB (%d%%)", stats.ramUsedGb, stats.ramTotalGb, stats.ramPercent),
                    color = palette.accentCoral,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
        }
    }
}

/**
 * 顶条「轻触锁屏」条：连点两下才锁屏，单点没有反应（防误触）。
 * 外观与性能监控胶囊同款：浅墨底 + 细描边 + 圆角 + 彩色小圆点。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LockBar(onLockScreen: () -> Unit) {
    val palette = LocalTuyaPalette.current
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(7.dp))
            .background(palette.inkPrimary.copy(alpha = 0.055f))
            .border(1.dp, palette.divider, RoundedCornerShape(7.dp))
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
                onDoubleClick = onLockScreen
            )
            .padding(horizontal = 8.dp, vertical = 2.5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(4.5.dp)
                .clip(CircleShape)
                .background(palette.accentMustard)
        )
        Text(
            text = "轻触锁屏",
            color = palette.inkPrimary,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun MetricPill(label: String, value: String, dotColor: Color) {
    val palette = LocalTuyaPalette.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.5.dp)) {
        Box(
            modifier = Modifier
                .size(4.5.dp)
                .clip(CircleShape)
                .background(dotColor)
        )
        Text(
            text = "$label:$value",
            color = palette.inkPrimary,
            fontSize = 9.5.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun SignalBarsIcon(level: Int, activeColor: Color, inactiveColor: Color) {
    Canvas(modifier = Modifier.size(width = 12.dp, height = 10.dp)) {
        val barW = size.width / 5.5f
        val gap = barW * 0.45f
        for (i in 0 until 4) {
            val h = size.height * (0.30f + i * 0.23f)
            val x = i * (barW + gap)
            drawRoundRect(
                color = if (i < level) activeColor else inactiveColor,
                topLeft = Offset(x, size.height - h),
                size = Size(barW, h),
                cornerRadius = CornerRadius(1.5f, 1.5f)
            )
        }
    }
}

@Composable
private fun WifiMiniIcon(level: Int, activeColor: Color, inactiveColor: Color) {
    Canvas(modifier = Modifier.size(width = 13.dp, height = 10.dp)) {
        val cx = size.width / 2f
        val bottomY = size.height * 0.88f
        drawCircle(
            color = if (level >= 1) activeColor else inactiveColor,
            radius = 1.6f,
            center = Offset(cx, bottomY)
        )
        val radii = listOf(size.height * 0.42f, size.height * 0.72f, size.height * 1.02f)
        radii.forEachIndexed { idx, r ->
            drawArc(
                color = if (level >= idx + 2) activeColor else inactiveColor,
                startAngle = 225f,
                sweepAngle = 90f,
                useCenter = false,
                topLeft = Offset(cx - r, bottomY - r),
                size = Size(r * 2f, r * 2f),
                style = Stroke(width = 1.6f, cap = StrokeCap.Round)
            )
        }
    }
}

@Composable
private fun BatteryMiniIcon(
    percent: Int,
    isCharging: Boolean,
    inkColor: Color,
    fillColor: Color
) {
    Canvas(modifier = Modifier.size(width = 18.dp, height = 10.dp)) {
        val bodyW = size.width - 2.5f
        val bodyH = size.height
        drawRoundRect(
            color = inkColor,
            topLeft = Offset(0f, 0.5f),
            size = Size(bodyW, bodyH - 1f),
            cornerRadius = CornerRadius(2.5f, 2.5f),
            style = Stroke(width = 1.3f)
        )
        drawRoundRect(
            color = inkColor,
            topLeft = Offset(bodyW + 0.8f, bodyH * 0.28f),
            size = Size(1.8f, bodyH * 0.44f),
            cornerRadius = CornerRadius(1f, 1f)
        )
        val pad = 2.1f
        val fillMax = (bodyW - pad * 2f).coerceAtLeast(1f)
        val fillW = fillMax * (percent.coerceIn(0, 100) / 100f)
        drawRoundRect(
            color = fillColor,
            topLeft = Offset(pad, pad),
            size = Size(fillW, (bodyH - pad * 2f).coerceAtLeast(1f)),
            cornerRadius = CornerRadius(1.2f, 1.2f)
        )
        if (isCharging) {
            drawCircle(
                color = Color(0xFFFFFFFF),
                radius = 1.6f,
                center = Offset(bodyW * 0.5f, bodyH * 0.5f)
            )
        }
    }
}

private fun formatTime(): String =
    SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
