package com.tuyaos.launcher.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.tuyaos.launcher.data.InstalledApp
import com.tuyaos.launcher.data.TombstoneEntry
import com.tuyaos.launcher.input.CursorStateBus
import com.tuyaos.launcher.ui.theme.LocalTuyaPalette
import kotlin.math.abs
import kotlin.math.exp

/** 与左侧 Dock 相同的高斯放大曲线：光标离图标中心越近放得越大，超出 1.4 倍半径恢复原大小。 */
private fun magnifyScale(pointerY: Float, centerY: Float?, radiusPx: Float): Float {
    if (pointerY.isNaN() || centerY == null) return 1.0f
    val d = abs(pointerY - centerY)
    if (d > radiusPx * 1.4f) return 1.0f
    val n = d / radiusPx
    return 1.0f + 0.36f * exp(-2.2f * n * n)
}

/**
 * 右侧竖向墓碑栏（安卓后台任务栏）：
 * - 宽度严格与左侧 Dock 一致 (62dp)
 * - 无数量限制，超出屏幕时通过上下流畅滑动查看
 * - 只显示真实后台：被切到后台且进程仍存活的应用（绿点）；进程已被系统回收的标灰
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun RightTombstoneBar(
    entries: List<TombstoneEntry>,
    appLookup: (String) -> InstalledApp?,
    onLaunchApp: (String) -> Unit,
    onDismissEntry: (String) -> Unit,
    onOpenAppInfo: (String) -> Unit,
    onClearAll: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalTuyaPalette.current
    val density = LocalDensity.current

    // 与左侧 Dock 相同的悬停放大：光标 X 落在墓碑栏范围内时，用光标 Y 算每个图标的高斯放大
    var pointerRootY by remember { mutableFloatStateOf(Float.NaN) }
    var barRootLeft by remember { mutableFloatStateOf(0f) }
    var barRootRight by remember { mutableFloatStateOf(200f) }

    DisposableEffect(Unit) {
        val listener: (Float, Float, Boolean) -> Unit = { cx, cy, visible ->
            val hoverBand = barRootLeft - with(density) { 26.dp.toPx() }
            pointerRootY = if (visible && cx in hoverBand..barRootRight) cy else Float.NaN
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
                barRootLeft = pos.x
                barRootRight = pos.x + coords.size.width
            }
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        when (event.type) {
                            PointerEventType.Enter, PointerEventType.Move -> {
                                val localY = event.changes.firstOrNull()?.position?.y
                                if (localY != null) {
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
            modifier = Modifier.fillMaxHeight(),
            color = palette.surfaceBar,
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.3.dp, palette.inkBorder.copy(alpha = 0.72f)),
            shadowElevation = 4.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "墓碑",
                    color = palette.inkSecondary,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(bottom = 4.dp)
                )

                if (entries.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "空",
                            color = palette.inkSecondary.copy(alpha = 0.55f),
                            fontSize = 10.sp
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentPadding = PaddingValues(vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(entries, key = { it.packageName }) { entry ->
                            val app = appLookup(entry.packageName)
                            if (app != null) {
                                var menuOpen by remember(entry.packageName) { mutableStateOf(false) }

                                // 每个图标自己算离光标的距离 → 高斯放大（LazyColumn 懒加载，滚出屏幕的不参与）
                                var myCenterY by remember(entry.packageName) { mutableStateOf<Float?>(null) }
                                val scale by animateFloatAsState(
                                    targetValue = magnifyScale(pointerRootY, myCenterY, radiusPx),
                                    animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium),
                                    label = "tombScale_${entry.packageName}"
                                )

                                Box {
                                    Box(
                                        modifier = Modifier
                                            .zIndex(if (scale > 1.05f) scale else 0f)
                                            .onGloballyPositioned { coords ->
                                                val pos = coords.positionInRoot()
                                                myCenterY = pos.y + coords.size.height * 0.5f
                                            }
                                            .graphicsLayer {
                                                scaleX = scale
                                                scaleY = scale
                                                // 右侧栏放大后向左推，与左侧 Dock 向右推对称
                                                translationX = -(scale - 1f) * 30f
                                            }
                                            .size(42.dp)
                                            .clip(RoundedCornerShape(11.dp))
                                            .combinedClickable(
                                                onClick = { onLaunchApp(entry.packageName) },
                                                onLongClick = { menuOpen = true }
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (app.icon != null) {
                                            Image(
                                                bitmap = app.icon,
                                                contentDescription = app.label,
                                                modifier = Modifier
                                                    .size(36.dp)
                                                    .clip(RoundedCornerShape(9.dp))
                                            )
                                        } else {
                                            Box(
                                                modifier = Modifier
                                                    .size(36.dp)
                                                    .clip(RoundedCornerShape(9.dp))
                                                    .background(palette.accentMustard.copy(alpha = 0.25f)),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(
                                                    app.label.take(1),
                                                    color = palette.inkPrimary,
                                                    fontSize = 13.sp,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }
                                        }

                                        // 指示点：绿 = 进程仍在后台存活（真墓碑）；灰 = 已被系统回收
                                        val statusColor = if (entry.isProcessAlive) {
                                            palette.accentMint
                                        } else {
                                            palette.inkSecondary.copy(alpha = 0.45f)
                                        }
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.BottomEnd)
                                                .size(9.dp)
                                                .clip(CircleShape)
                                                .background(statusColor)
                                                .border(1.2.dp, palette.surfaceCard, CircleShape)
                                        )
                                    }

                                    DropdownMenu(
                                        expanded = menuOpen,
                                        onDismissRequest = { menuOpen = false },
                                        modifier = Modifier.background(palette.surfaceCard)
                                    ) {
                                        DropdownMenuItem(
                                            text = { Text("切回 ${app.label}", color = palette.inkPrimary, fontSize = 12.sp) },
                                            onClick = { menuOpen = false; onLaunchApp(entry.packageName) }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("从墓碑栏移除", color = palette.accentCoral, fontSize = 12.sp) },
                                            onClick = { menuOpen = false; onDismissEntry(entry.packageName) }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("应用详情 / 强停", color = palette.inkSecondary, fontSize = 11.sp) },
                                            onClick = { menuOpen = false; onOpenAppInfo(entry.packageName) }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("清空全部墓碑记录", color = palette.inkSecondary, fontSize = 11.sp) },
                                            onClick = { menuOpen = false; onClearAll() }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // 底部后台数量徽标
                Text(
                    text = "${entries.size}",
                    color = palette.inkSecondary.copy(alpha = 0.75f),
                    fontSize = 9.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 3.dp)
                )
            }
        }
    }
}
