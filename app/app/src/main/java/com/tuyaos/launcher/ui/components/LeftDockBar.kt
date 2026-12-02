package com.tuyaos.launcher.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.tuyaos.launcher.R
import com.tuyaos.launcher.data.InstalledApp
import com.tuyaos.launcher.input.CursorStateBus
import com.tuyaos.launcher.ui.theme.LocalTuyaPalette
import kotlin.math.abs
import kotlin.math.exp

/**
 * 右侧竖向 macOS 级 Dock 栏：
 * - 固定宽度 62dp（与左侧最近访问栏严格等宽）
 * - 有数量上限：[第1位 应用库] + [第2位 访达] + 最多 N 个常用应用
 * - 苹果级鱼眼抛物线放大：同时响应鼠标悬停、触摸滑过与涂鸦虚拟光标(CursorStateBus)
 * - 位于屏幕右侧，放大时向左平滑推开，零重排、60fps 丝滑低功耗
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
    val density = LocalDensity.current

    // 当前指向的 Y 坐标（根窗口像素坐标）；Float.NaN 表示未悬停
    var pointerRootY by remember { mutableFloatStateOf(Float.NaN) }
    var dockRootLeft by remember { mutableFloatStateOf(0f) }
    var dockRootRight by remember { mutableFloatStateOf(200f) }
    val itemCenterYMap = remember { mutableStateMapOf<String, Float>() }

    // 订阅涂鸦虚拟光标位置，让黑莓触控板移动光标扫过右侧 Dock 时丝滑放大
    DisposableEffect(Unit) {
        val listener: (Float, Float, Boolean) -> Unit = { cx, cy, visible ->
            val hoverBand = dockRootLeft - with(density) { 26.dp.toPx() }
            pointerRootY = if (visible && cx in hoverBand..dockRootRight) cy else Float.NaN
        }
        CursorStateBus.addListener(listener)
        onDispose { CursorStateBus.removeListener(listener) }
    }

    val radiusPx = with(density) { 86.dp.toPx() }

    Box(
        modifier = modifier
            .fillMaxHeight()
            .width(62.dp)
            .padding(vertical = 10.dp, horizontal = 4.dp)
            .onGloballyPositioned { coords ->
                val pos = coords.positionInRoot()
                dockRootLeft = pos.x
                dockRootRight = pos.x + coords.size.width
            }
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        when (event.type) {
                            PointerEventType.Enter, PointerEventType.Move -> {
                                val localY = event.changes.firstOrNull()?.position?.y
                                if (localY != null) {
                                    // 把本地 Y 近似映射到根坐标（顶条 36dp + 10dp padding）
                                    pointerRootY = localY + with(density) { 46.dp.toPx() }
                                }
                            }
                            PointerEventType.Exit, PointerEventType.Release -> {
                                pointerRootY = Float.NaN
                            }
                            else -> Unit
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Surface(
            color = palette.surfaceBar,
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.3.dp, palette.inkBorder.copy(alpha = 0.72f)),
            shadowElevation = 4.dp
        ) {
            Column(
                modifier = Modifier.padding(vertical = 8.dp, horizontal = 5.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                // 第 1 位固定：应用库
                DockIconSlot(
                    slotKey = "fixed_apps",
                    label = "应用",
                    drawableRes = R.drawable.ic_tuya_apps,
                    bitmap = null,
                    pointerRootY = pointerRootY,
                    radiusPx = radiusPx,
                    onCenterMeasured = { itemCenterYMap["fixed_apps"] = it },
                    centerY = itemCenterYMap["fixed_apps"],
                    accentDot = palette.accentCobalt,
                    onClick = onOpenAppDrawer,
                    onLongClick = onOpenSettings
                )

                // 第 2 位固定：内置访达
                DockIconSlot(
                    slotKey = "fixed_finder",
                    label = "访达",
                    drawableRes = R.drawable.ic_tuya_finder,
                    bitmap = null,
                    pointerRootY = pointerRootY,
                    radiusPx = radiusPx,
                    onCenterMeasured = { itemCenterYMap["fixed_finder"] = it },
                    centerY = itemCenterYMap["fixed_finder"],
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
                val pinned = dockApps.take(maxUserApps)
                pinned.forEach { app ->
                    var menuOpen by remember(app.packageName) { mutableStateOf(false) }
                    Box {
                        DockIconSlot(
                            slotKey = app.packageName,
                            label = app.label,
                            drawableRes = null,
                            bitmap = app.icon,
                            pointerRootY = pointerRootY,
                            radiusPx = radiusPx,
                            onCenterMeasured = { itemCenterYMap[app.packageName] = it },
                            centerY = itemCenterYMap[app.packageName],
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
    slotKey: String,
    label: String,
    drawableRes: Int?,
    bitmap: ImageBitmap?,
    pointerRootY: Float,
    radiusPx: Float,
    onCenterMeasured: (Float) -> Unit,
    centerY: Float?,
    accentDot: Color?,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val palette = LocalTuyaPalette.current

    // 高斯平滑距离倍率计算（无重排，仅 graphicsLayer）
    val targetScale = remember(pointerRootY, centerY) {
        if (pointerRootY.isNaN() || centerY == null) {
            1.0f
        } else {
            val d = abs(pointerRootY - centerY)
            if (d > radiusPx * 1.4f) 1.0f
            else {
                val n = d / radiusPx
                1.0f + 0.36f * exp(-2.2f * n * n)
            }
        }
    }

    val animScale by animateFloatAsState(
        targetValue = targetScale,
        animationSpec = spring(
            dampingRatio = 0.72f,
            stiffness = Spring.StiffnessMedium
        ),
        label = "dockScale_$slotKey"
    )

    // 位于屏幕右侧，放大时向左平滑推开
    val shiftLeftPx = -(animScale - 1f) * 32f

    Box(
        modifier = Modifier
            .zIndex(if (animScale > 1.05f) animScale else 0f)
            .size(44.dp)
            .onGloballyPositioned { coords ->
                val pos = coords.positionInRoot()
                onCenterMeasured(pos.y + coords.size.height * 0.5f)
            }
            .graphicsLayer {
                scaleX = animScale
                scaleY = animScale
                translationX = shiftLeftPx
            }
            .clip(RoundedCornerShape(12.dp))
            .combinedClickable(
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
                        .background(palette.accentCobalt.copy(alpha = 0.2f)),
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
