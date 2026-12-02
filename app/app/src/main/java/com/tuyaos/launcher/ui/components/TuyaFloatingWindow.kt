package com.tuyaos.launcher.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tuyaos.launcher.ui.theme.LocalTuyaPalette

/**
 * 浮窗配色，与 TextPreviewEditorOverlay 完全一致：
 * 外框、顶条、底栏是素雅涂鸦风并跟随深浅主题；正文区严守零纹理纯色（浅色纯白 / 深色纯净素炭）。
 */
@Immutable
data class TuyaWindowColors(
    val headerBg: Color,
    val footerBg: Color,
    val bodyBg: Color,
    val text: Color,
    val muted: Color,
    val chipBg: Color,
    val chipBorder: Color,
    val cardBg: Color,
    val divider: Color
) {
    companion object {
        @Composable
        fun current(): TuyaWindowColors {
            val palette = LocalTuyaPalette.current
            return if (palette.isDark) {
                TuyaWindowColors(
                    headerBg = Color(0xFF2B3038),
                    footerBg = Color(0xFF252A31),
                    bodyBg = Color(0xFF1C1F24),
                    text = Color(0xFFECEAE2),
                    muted = Color(0xFF9BA3AE),
                    chipBg = Color(0xFF363C47),
                    chipBorder = Color(0x44F2EFE8),
                    cardBg = Color(0xFF242930),
                    divider = Color(0x2AF2EFE8)
                )
            } else {
                TuyaWindowColors(
                    headerBg = Color(0xFFF6F3EC),
                    footerBg = Color(0xFFFAF8F4),
                    bodyBg = Color.White,
                    text = Color(0xFF1A1D21),
                    muted = Color(0xFF5A626E),
                    chipBg = Color.White,
                    chipBorder = Color(0x331E2126),
                    cardBg = Color(0xFFFAFAF8),
                    divider = Color(0x221A1D21)
                )
            }
        }
    }
}

/** 顶条左侧的四色微墨点（珊瑚 / 芥末 / 薄荷 / 钴蓝） */
@Composable
fun TuyaInkDots() {
    val palette = LocalTuyaPalette.current
    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        Box(Modifier.size(5.dp).clip(CircleShape).background(palette.accentCoral))
        Box(Modifier.size(5.dp).clip(CircleShape).background(palette.accentMustard))
        Box(Modifier.size(5.dp).clip(CircleShape).background(palette.accentMint))
        Box(Modifier.size(5.dp).clip(CircleShape).background(palette.accentCobalt))
    }
}

/** 浮窗顶条 / 工具排上的小胶囊按钮（与文本编辑器的按钮同款） */
@Composable
fun TuyaWindowChip(
    label: String,
    bg: Color,
    border: Color,
    textColor: Color,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(7.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(7.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = textColor,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
    }
}

/**
 * 涂鸦OS 统一的非全屏浮窗外壳（备忘录 / PDF 浏览 / 图片浏览共用）：
 * 半透明遮罩 + 16dp 圆角炭黑描边卡片 + [涂鸦顶条（墨点 · 类型徽标 · 标题 · 右侧操作）] + 可选工具排 +
 * 纯色正文区 + 可选底栏。点遮罩等于关闭（[onDismiss]）。
 */
@Composable
fun TuyaFloatingWindow(
    title: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    badge: String? = null,
    badgeColor: Color = LocalTuyaPalette.current.accentCobalt,
    titleTrailing: @Composable RowScope.() -> Unit = {},
    headerActions: @Composable RowScope.() -> Unit = {},
    toolbar: (@Composable RowScope.() -> Unit)? = null,
    footer: (@Composable RowScope.() -> Unit)? = null,
    content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit
) {
    val palette = LocalTuyaPalette.current
    val colors = TuyaWindowColors.current()

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0x52101317))
            .clickable(onClick = onDismiss)
            .padding(top = 46.dp, bottom = 24.dp, start = 26.dp, end = 26.dp)
            .imePadding(),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.92f)
                .clickable(enabled = false) {},
            color = colors.bodyBg,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.6.dp, palette.inkBorder.copy(alpha = 0.88f)),
            shadowElevation = 14.dp
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.headerBg)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        TuyaInkDots()

                        if (badge != null) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(badgeColor.copy(alpha = 0.16f))
                                    .border(1.dp, badgeColor.copy(alpha = 0.55f), RoundedCornerShape(5.dp))
                                    .padding(horizontal = 5.dp, vertical = 1.dp)
                            ) {
                                Text(
                                    text = badge,
                                    color = badgeColor,
                                    fontSize = 8.5.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = title,
                                color = palette.inkPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                // weight(fill = false)：先让右侧的附加信息量够宽度，标题再用剩下的空间
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            titleTrailing()
                        }

                        headerActions()
                    }

                    if (toolbar != null) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 10.dp, end = 10.dp, bottom = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            toolbar()
                        }
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(1.2.dp)
                            .background(palette.divider)
                    )
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .background(colors.bodyBg),
                    content = content
                )

                if (footer != null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(palette.divider)
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(colors.footerBg)
                            .padding(horizontal = 12.dp, vertical = 5.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                        content = footer
                    )
                }
            }
        }
    }
}

/** 底栏左侧的等宽小字 */
@Composable
fun TuyaFooterText(text: String) {
    Text(
        text = text,
        color = TuyaWindowColors.current().muted,
        fontSize = 9.5.sp,
        fontFamily = FontFamily.Monospace,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
}

/** 底栏右侧的灰色说明字（不可点） */
@Composable
fun TuyaFooterNote(text: String) {
    Text(
        text = text,
        color = TuyaWindowColors.current().muted.copy(alpha = 0.85f),
        fontSize = 9.5.sp,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
}

/** 底栏右侧的可点链接字（如「外部打开 ↗」） */
@Composable
fun TuyaFooterLink(text: String, onClick: () -> Unit) {
    val palette = LocalTuyaPalette.current
    Text(
        text = text,
        color = palette.accentCobalt,
        fontSize = 9.5.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier
            .clip(RoundedCornerShape(5.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 2.dp)
    )
}
