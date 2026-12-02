package com.tuyaos.launcher.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tuyaos.launcher.data.DesktopRepository
import com.tuyaos.launcher.data.PdfPageRenderer
import com.tuyaos.launcher.ui.theme.LocalTuyaPalette
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.roundToInt

/** 缩放档位：1.0 = 适应窗口宽度 */
private val PDF_ZOOM_STEPS = floatArrayOf(0.6f, 0.75f, 1f, 1.3f, 1.7f, 2.2f, 2.8f, 3.5f)
private const val PDF_FIT_INDEX = 2
private const val PDF_ZOOMED_INDEX = 5

/**
 * 内置只读 PDF 浏览浮窗：
 * - 不跳出启动器、不可编辑；页面按窗口宽度渲染，竖向连续滚动
 * - 双指张合分档缩放（单指滑动仍是滚动），双击在「适应宽度 / 放大」间切换；放大后每页可左右拖动
 * - 顶条显示当前页 / 总页数，可一键翻上一页 / 下一页
 */
@Composable
fun PdfViewerOverlay(
    file: File,
    onOpenWithSystem: (File) -> Unit,
    onClose: () -> Unit
) {
    val palette = LocalTuyaPalette.current
    val colors = TuyaWindowColors.current()
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()

    val renderer = remember(file.absolutePath) { PdfPageRenderer(file) }
    val listState: LazyListState = rememberLazyListState()
    val hScroll = rememberScrollState()

    var pageCount by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var zoomIndex by remember { mutableIntStateOf(PDF_FIT_INDEX) }
    var viewportW by remember { mutableIntStateOf(0) }

    LaunchedEffect(file.absolutePath) {
        runCatching { renderer.open() }
            .onSuccess { pageCount = it.pageCount }
            .onFailure { error = it.message ?: "无法打开这份 PDF" }
        loading = false
    }
    DisposableEffect(file.absolutePath) {
        onDispose { renderer.close() }
    }

    val currentPage by remember { derivedStateOf { listState.firstVisibleItemIndex + 1 } }

    fun stepZoom(delta: Int) {
        zoomIndex = (zoomIndex + delta).coerceIn(0, PDF_ZOOM_STEPS.lastIndex)
    }

    fun goToPage(page: Int) {
        if (pageCount <= 0) return
        val target = (page - 1).coerceIn(0, pageCount - 1)
        scope.launch { listState.animateScrollToItem(target) }
    }

    TuyaFloatingWindow(
        title = file.name,
        badge = "PDF",
        badgeColor = palette.accentCoral,
        onDismiss = onClose,
        titleTrailing = {
            if (pageCount > 0) {
                Text(
                    text = "$currentPage / $pageCount",
                    color = palette.inkSecondary,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    softWrap = false
                )
            }
        },
        headerActions = {
            TuyaWindowChip(
                label = "适应",
                bg = if (zoomIndex == PDF_FIT_INDEX) palette.accentCobalt else colors.chipBg,
                border = palette.accentCobalt.copy(alpha = 0.75f),
                textColor = if (zoomIndex == PDF_FIT_INDEX) Color.White else palette.inkPrimary,
                onClick = { zoomIndex = PDF_FIT_INDEX }
            )
            Spacer(Modifier.width(5.dp))
            TuyaWindowChip("−", colors.chipBg, colors.chipBorder, palette.inkPrimary, enabled = zoomIndex > 0) { stepZoom(-1) }
            Spacer(Modifier.width(5.dp))
            TuyaWindowChip("+", colors.chipBg, colors.chipBorder, palette.inkPrimary, enabled = zoomIndex < PDF_ZOOM_STEPS.lastIndex) { stepZoom(1) }
            Spacer(Modifier.width(5.dp))
            TuyaWindowChip(
                label = "关闭",
                bg = palette.accentCoral.copy(alpha = 0.18f),
                border = palette.accentCoral.copy(alpha = 0.72f),
                textColor = palette.inkPrimary,
                onClick = onClose
            )
        },
        toolbar = {
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                TuyaWindowChip(
                    "‹ 上一页", colors.chipBg, colors.chipBorder, palette.inkPrimary,
                    enabled = currentPage > 1
                ) { goToPage(currentPage - 1) }
                TuyaWindowChip(
                    "下一页 ›", colors.chipBg, colors.chipBorder, palette.inkPrimary,
                    enabled = currentPage < pageCount
                ) { goToPage(currentPage + 1) }
                TuyaWindowChip(
                    "回首页", colors.chipBg, colors.chipBorder, palette.inkPrimary,
                    enabled = currentPage > 1
                ) { goToPage(1) }
            }
            Text(
                text = "双指缩放 · 双击放大",
                color = colors.muted,
                fontSize = 9.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        footer = {
            TuyaFooterText("${DesktopRepository.formatFileSize(file.length())} · 只读浏览 · 不改原文件")
            TuyaFooterLink("外部打开 ↗") { onOpenWithSystem(file) }
        }
    ) {
        when {
            loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("读取中…", color = colors.muted, fontSize = 12.sp)
            }

            error != null -> Column(
                modifier = Modifier.align(Alignment.Center).padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(error ?: "无法打开", color = palette.accentCoral, fontSize = 12.sp, textAlign = TextAlign.Center)
                TuyaWindowChip(
                    label = "使用其他应用打开",
                    bg = colors.headerBg,
                    border = palette.inkBorder,
                    textColor = palette.inkPrimary,
                    onClick = { onOpenWithSystem(file) }
                )
            }

            else -> Box(
                modifier = Modifier
                    .fillMaxSize()
                    .onSizeChanged { viewportW = it.width }
            ) {
                if (viewportW > 0) {
                    val pageW = (viewportW * PDF_ZOOM_STEPS[zoomIndex]).roundToInt()
                    val pageWDp = with(density) { pageW.toDp() }
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxSize()
                            .pdfPinchZoom(onStep = { stepZoom(it) })
                            .pointerInput(Unit) {
                                detectTapGestures(
                                    onDoubleTap = {
                                        zoomIndex = if (zoomIndex != PDF_FIT_INDEX) PDF_FIT_INDEX else PDF_ZOOMED_INDEX
                                    }
                                )
                            },
                        contentPadding = PaddingValues(vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(pageCount, key = { it }) { index ->
                            PdfPageItem(
                                renderer = renderer,
                                index = index,
                                pageWidthDp = pageWDp,
                                pageWidthPx = pageW,
                                pageNumberText = "${index + 1}",
                                muted = colors.muted,
                                hScroll = hScroll
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 双指张合 → 分档缩放。放在 Initial 阶段：两指一落下就先于列表的滚动手势拿到事件并消费，
 * 单指滑动则完全不拦，仍然是正常的上下滚动。
 */
@OptIn(ExperimentalFoundationApi::class)
private fun Modifier.pdfPinchZoom(onStep: (Int) -> Unit): Modifier = pointerInput(Unit) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        var zoomAccum = 1f
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val pressed = event.changes.filter { it.pressed }
            if (pressed.isEmpty()) break
            if (pressed.size >= 2) {
                val zoomChange = event.calculateZoom()
                if (zoomChange != 1f) {
                    zoomAccum *= zoomChange
                    event.changes.forEach { if (it.positionChanged()) it.consume() }
                }
                if (zoomAccum > 1.25f) {
                    onStep(1)
                    zoomAccum = 1f
                } else if (zoomAccum < 0.8f) {
                    onStep(-1)
                    zoomAccum = 1f
                }
            }
        }
    }
}

@Composable
private fun PdfPageItem(
    renderer: PdfPageRenderer,
    index: Int,
    pageWidthDp: Dp,
    pageWidthPx: Int,
    pageNumberText: String,
    muted: Color,
    hScroll: ScrollState
) {
    val aspect = renderer.aspectOf(index)
    var bitmap by remember(index, pageWidthPx) { mutableStateOf<ImageBitmap?>(null) }

    LaunchedEffect(index, pageWidthPx) {
        bitmap = renderer.renderPage(index, pageWidthPx)?.asImageBitmap()
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(hScroll),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .width(pageWidthDp)
                .aspectRatio(aspect)
                .shadow(3.dp, RoundedCornerShape(3.dp))
                .clip(RoundedCornerShape(3.dp))
                .background(Color.White),
            contentAlignment = Alignment.Center
        ) {
            val bmp = bitmap
            if (bmp != null) {
                Image(
                    bitmap = bmp,
                    contentDescription = "第 ${index + 1} 页",
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Text("…", color = Color(0xFF9AA0A8), fontSize = 13.sp)
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = pageNumberText,
            color = muted.copy(alpha = 0.8f),
            fontSize = 9.sp,
            fontFamily = FontFamily.Monospace
        )
    }
}
