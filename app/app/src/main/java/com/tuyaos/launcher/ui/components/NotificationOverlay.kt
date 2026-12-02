package com.tuyaos.launcher.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tuyaos.launcher.data.TuyaNotificationBus
import com.tuyaos.launcher.data.TuyaNotificationItem
import com.tuyaos.launcher.ui.theme.LocalTuyaPalette
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * 右上角通知横幅 & 通知中心（纯触屏）：
 * - 新通知从右上角滑出，默认 6.5 秒自动收起横幅（仍留在通知中心）
 * - 手指向右轻划即可消除；点按通知直接打开原 App
 */
@Composable
fun MacNotificationStack(
    notifications: List<TuyaNotificationItem>,
    centerOpen: Boolean,
    hasNotificationPermission: Boolean,
    onRequestPermission: () -> Unit,
    onCloseCenter: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalTuyaPalette.current

    // 处于中心展开模式时显示全部；否则只显示最新最多 3 条活跃横幅
    val visibleItems = remember(notifications, centerOpen) {
        if (centerOpen) notifications else notifications.filter { it.isBannerVisible }.take(3)
    }

    Column(
        modifier = modifier
            .width(248.dp)
            .padding(top = 6.dp, end = 6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        horizontalAlignment = Alignment.End
    ) {
        if (centerOpen) {
            Surface(
                color = palette.surfaceCard,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.3.dp, palette.inkBorder.copy(alpha = 0.75f)),
                shadowElevation = 6.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "通知中心 (${notifications.size})",
                            color = palette.inkPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (notifications.isNotEmpty()) {
                                Text(
                                    text = "全部清除",
                                    color = palette.accentCoral,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.clickable { TuyaNotificationBus.clearAll() }
                                )
                            }
                            Text(
                                text = "收起",
                                color = palette.accentCobalt,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.clickable { onCloseCenter() }
                            )
                        }
                    }

                    Spacer(Modifier.height(6.dp))

                    if (!hasNotificationPermission) {
                        Text(
                            text = "尚未开启「通知使用权」，开启后即可在右上角接收微信 / 系统通知，向右滑动可消除。",
                            color = palette.inkSecondary,
                            fontSize = 10.sp,
                            lineHeight = 14.sp
                        )
                        Spacer(Modifier.height(6.dp))
                        SmallGraffitiChip("前往开启通知权限", palette.accentCoral, onRequestPermission)
                    } else if (notifications.isEmpty()) {
                        Text(
                            text = "暂无未读通知",
                            color = palette.inkSecondary,
                            fontSize = 11.sp,
                            modifier = Modifier.padding(vertical = 10.dp)
                        )
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(260.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            items(notifications, key = { it.key }) { item ->
                                NotificationCard(item = item, autoDismiss = false)
                            }
                        }
                    }
                }
            }
        } else {
            visibleItems.forEach { item ->
                AnimatedVisibility(
                    visible = true,
                    enter = slideInHorizontally(initialOffsetX = { it }) + fadeIn(),
                    exit = slideOutHorizontally(targetOffsetX = { it }) + fadeOut()
                ) {
                    NotificationCard(item = item, autoDismiss = true)
                }
            }
        }
    }
}

@Composable
private fun NotificationCard(item: TuyaNotificationItem, autoDismiss: Boolean) {
    val palette = LocalTuyaPalette.current
    var dragOffsetX by remember(item.key) { mutableFloatStateOf(0f) }

    // 横幅默认 6.5 秒后自动收起
    if (autoDismiss) {
        LaunchedEffect(item.key) {
            delay(6500L)
            TuyaNotificationBus.hideBannerOnly(item.key)
        }
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .offset { IntOffset(dragOffsetX.roundToInt(), 0) }
            .pointerInput(item.key) {
                detectHorizontalDragGestures(
                    onDragEnd = {
                        if (dragOffsetX > 72f) {
                            TuyaNotificationBus.dismissNotification(item.key)
                        } else {
                            dragOffsetX = 0f
                        }
                    },
                    onDragCancel = { dragOffsetX = 0f }
                ) { _, dragAmount ->
                    dragOffsetX = (dragOffsetX + dragAmount).coerceAtLeast(0f)
                }
            }
            .clickable {
                runCatching { item.contentIntent?.send() }
                TuyaNotificationBus.dismissNotification(item.key)
            },
        color = palette.surfaceCard,
        shape = RoundedCornerShape(13.dp),
        border = BorderStroke(1.2.dp, palette.inkBorder.copy(alpha = 0.7f)),
        shadowElevation = 5.dp
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(palette.accentCobalt)
                    )
                    Text(
                        text = item.appName,
                        color = palette.inkSecondary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = formatNotifTime(item.postTime),
                    color = palette.inkSecondary,
                    fontSize = 9.sp
                )
            }
            Spacer(Modifier.height(3.dp))
            Text(
                text = item.title,
                color = palette.inkPrimary,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (item.text.isNotEmpty()) {
                Text(
                    text = item.text,
                    color = palette.inkSecondary,
                    fontSize = 10.5.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    lineHeight = 14.sp
                )
            }
        }
    }
}

private fun formatNotifTime(ms: Long): String =
    SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(ms))
