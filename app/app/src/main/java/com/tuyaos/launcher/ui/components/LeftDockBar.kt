package com.tuyaos.launcher.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tuyaos.launcher.R
import com.tuyaos.launcher.data.InstalledApp
import com.tuyaos.launcher.ui.theme.LocalTuyaPalette

/**
 * 右侧竖向 Dock 栏（纯触屏）：
 * - 固定宽度 62dp（与左侧栏严格等宽）；背板高度严格跟随图标数量，4~7 个都自适应，底部绝不留空
 * - 极端情况（小屏 + 7 个）一列放不下时栏内可上下滚动，不溢出也不截断
 * - 第 1 位 应用库、第 2 位 内置访达，其后为常用应用（有数量上限）
 * - 指按下时轻微回弹，无鼠标悬停放大
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LeftDockBar(
    dockApps: List<InstalledApp>,
    maxUserApps: Int,
    onOpenAppDrawer: () -> Unit,
    onOpenFinder: () -> Unit,
    onLaunchApp: (String) -> Unit,
    onUnpinApp: (String) -> Unit,
    onOpenAppInfo: (String) -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalTuyaPalette.current

    Box(
        modifier = modifier
            .fillMaxHeight()
            .width(62.dp)
            .padding(vertical = 10.dp, horizontal = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        // 背板不撑满整列：高度 = 内容高度，几个图标就多高，底部不会空出一截
        Surface(
            color = palette.surfaceBar,
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.3.dp, palette.inkBorder.copy(alpha = 0.72f)),
            shadowElevation = 4.dp
        ) {
            Column(
                modifier = Modifier
                    // 极端情况（可用高度不够）时在栏内滚动，而不是溢出或被裁掉
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = 8.dp, horizontal = 5.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                // 第 1 位固定：应用库
                DockIconSlot(
                    label = "应用",
                    drawableRes = R.drawable.ic_tuya_apps,
                    bitmap = null,
                    accentDot = palette.accentCobalt,
                    onClick = onOpenAppDrawer,
                    onLongClick = onOpenSettings
                )

                // 第 2 位固定：内置访达
                DockIconSlot(
                    label = "访达",
                    drawableRes = R.drawable.ic_tuya_finder,
                    bitmap = null,
                    accentDot = palette.accentMint,
                    onClick = onOpenFinder,
                    onLongClick = onOpenFinder
                )

                // 手绘风格分隔细条
                Box(
                    modifier = Modifier
                        .width(30.dp)
                        .height(1.5.dp)
                        .clip(CircleShape)
                        .background(palette.inkBorder.copy(alpha = 0.25f))
                )

                // 第 3..N 位：常用应用（有数量上限）
                dockApps.take(maxUserApps).forEach { app ->
                    var menuOpen by remember(app.packageName) { mutableStateOf(false) }
                    Box {
                        DockIconSlot(
                            label = app.label,
                            drawableRes = null,
                            bitmap = app.icon,
                            accentDot = null,
                            onClick = { onLaunchApp(app.packageName) },
                            onLongClick = { menuOpen = true }
                        )
                        DropdownMenu(
                            expanded = menuOpen,
                            onDismissRequest = { menuOpen = false },
                            modifier = Modifier.background(palette.surfaceCard)
                        ) {
                            DropdownMenuItem(
                                text = { Text("打开 ${app.label}", color = palette.inkPrimary, fontSize = 12.sp) },
                                onClick = { menuOpen = false; onLaunchApp(app.packageName) }
                            )
                            DropdownMenuItem(
                                text = { Text("从 Dock 栏移除", color = palette.accentCoral, fontSize = 12.sp) },
                                onClick = { menuOpen = false; onUnpinApp(app.packageName) }
                            )
                            DropdownMenuItem(
                                text = { Text("应用详情", color = palette.inkSecondary, fontSize = 11.sp) },
                                onClick = { menuOpen = false; onOpenAppInfo(app.packageName) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DockIconSlot(
    label: String,
    drawableRes: Int?,
    bitmap: ImageBitmap?,
    accentDot: Color?,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val palette = LocalTuyaPalette.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.90f else 1f,
        animationSpec = spring(stiffness = 900f),
        label = "dockPress_$label"
    )

    Box(
        modifier = Modifier
            .size(44.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(12.dp))
            .combinedClickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick,
                onLongClick = onLongClick
            ),
        contentAlignment = Alignment.Center
    ) {
        when {
            drawableRes != null -> {
                Image(
                    painter = painterResource(drawableRes),
                    contentDescription = label,
                    modifier = Modifier.size(40.dp)
                )
            }
            bitmap != null -> {
                Image(
                    bitmap = bitmap,
                    contentDescription = label,
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(10.dp))
                )
            }
            else -> {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(palette.accentCobalt.copy(alpha = 0.2f))
                        .clickable(onClick = onClick),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label.take(1),
                        color = palette.inkPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        if (accentDot != null) {
            // 位于屏幕右侧，指示条贴右外缘
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .size(width = 3.dp, height = 10.dp)
                    .clip(CircleShape)
                    .background(accentDot)
            )
        }
    }
}
