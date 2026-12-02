package com.tuyaos.launcher.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tuyaos.launcher.ui.theme.LocalTuyaPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 涂鸦OS 内置非全屏浮窗文本预览与批注编辑器（支持 MD / TXT）：
 * - 联动设置中的「浅色 / 深色」主题：
 *   * 外框、顶条与底栏采用素雅涂鸦风并随主题切换；
 *   * 正文阅读与编辑区零涂鸦纹理（浅色模式纯白 #FFFFFF，深色模式纯净素炭 #1C1F24）
 * - 支持多步「撤回」、显式「保存」以及未保存时的「保存并关闭 / 不保存直接关闭 / 继续编辑」确认
 * - 默认可直接点任意文字处落笔批注，MD 文件支持「编辑 / 预览」一键切换
 */
@Composable
fun TextPreviewEditorOverlay(
    file: File,
    onOpenWithSystem: (File) -> Unit,
    onSaved: () -> Unit,
    onClose: () -> Unit
) {
    val palette = LocalTuyaPalette.current
    val scope = rememberCoroutineScope()
    val isMarkdown = remember(file.absolutePath) {
        file.extension.lowercase() in setOf("md", "markdown")
    }

    // 联动深/浅色主题的纯色阅读与顶条色板（正文区严守零纹理纯色）
    val headerBg = if (palette.isDark) Color(0xFF2B3038) else Color(0xFFF6F3EC)
    val footerBg = if (palette.isDark) Color(0xFF252A31) else Color(0xFFFAF8F4)
    val editorBodyBg = if (palette.isDark) Color(0xFF1C1F24) else Color.White
    val editorTextColor = if (palette.isDark) Color(0xFFECEAE2) else Color(0xFF1A1D21)
    val editorMutedColor = if (palette.isDark) Color(0xFF9BA3AE) else Color(0xFF5A626E)
    val chipNeutralBg = if (palette.isDark) Color(0xFF363C47) else Color.White
    val chipNeutralBorder = if (palette.isDark) Color(0x44F2EFE8) else Color(0x331E2126)

    var textValue by remember(file.absolutePath) { mutableStateOf(TextFieldValue("")) }
    var lastSavedContent by remember(file.absolutePath) { mutableStateOf("") }
    var loaded by remember(file.absolutePath) { mutableStateOf(false) }
    var loadError by remember(file.absolutePath) { mutableStateOf<String?>(null) }
    var previewMode by remember(file.absolutePath) { mutableStateOf(false) }
    var fontSizeSp by remember { mutableFloatStateOf(13.5f) }
    var saveStatusText by remember(file.absolutePath) { mutableStateOf("已就绪") }
    var showUnsavedDialog by remember(file.absolutePath) { mutableStateOf(false) }

    // 多步撤回栈（最多保留 50 步快照）
    val undoStack = remember(file.absolutePath) { mutableStateListOf<TextFieldValue>() }
    var lastSnapshotMs by remember(file.absolutePath) { mutableLongStateOf(0L) }

    val hasUnsavedChanges = loaded && loadError == null && textValue.text != lastSavedContent

    fun pushUndoSnapshot(prev: TextFieldValue, force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && undoStack.isNotEmpty() && now - lastSnapshotMs < 650L &&
            kotlin.math.abs(prev.text.length - undoStack.last().text.length) < 6
        ) {
            return
        }
        if (undoStack.lastOrNull()?.text != prev.text) {
            undoStack.add(prev)
            if (undoStack.size > 50) undoStack.removeAt(0)
            lastSnapshotMs = now
        }
    }

    fun applyTextChange(next: TextFieldValue, forceSnapshot: Boolean = false) {
        if (next.text != textValue.text) {
            pushUndoSnapshot(textValue, force = forceSnapshot)
            saveStatusText = "未保存"
        }
        textValue = next
    }

    fun performUndo() {
        if (undoStack.isEmpty()) return
        val prev = undoStack.removeAt(undoStack.lastIndex)
        textValue = prev
        saveStatusText = if (prev.text == lastSavedContent) "已还原至保存状态" else "已撤回（未保存）"
    }

    suspend fun persistNow(content: String): Boolean {
        if (!loaded || loadError != null) return false
        val ok = withContext(Dispatchers.IO) {
            runCatching {
                file.writeText(content, Charsets.UTF_8)
                true
            }.getOrDefault(false)
        }
        if (ok) {
            lastSavedContent = content
            saveStatusText = "已保存 ${SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())}"
            onSaved()
        } else {
            saveStatusText = "保存失败（请检查权限）"
        }
        return ok
    }

    // 异步读取文件内容
    LaunchedEffect(file.absolutePath) {
        val result = withContext(Dispatchers.IO) {
            runCatching {
                if (!file.exists()) error("文件不存在")
                if (file.length() > 2_000_000L) error("文件超过 2MB，建议使用外部应用打开")
                file.readText(Charsets.UTF_8)
            }
        }
        result.onSuccess { content ->
            textValue = TextFieldValue(content)
            lastSavedContent = content
            undoStack.clear()
            loaded = true
            loadError = null
            saveStatusText = "已加载"
        }.onFailure { err ->
            loadError = err.message ?: "无法读取文件"
            loaded = true
        }
    }

    fun requestClose() {
        if (hasUnsavedChanges) {
            showUnsavedDialog = true
        } else {
            onClose()
        }
    }

    fun insertAnnotationAtCursor() {
        previewMode = false
        val cur = textValue
        val selStart = cur.selection.start.coerceIn(0, cur.text.length)
        val selEnd = cur.selection.end.coerceIn(selStart, cur.text.length)
        val marker = "【批注：】"
        val updatedText = buildString {
            append(cur.text.substring(0, selStart))
            append(marker)
            append(cur.text.substring(selEnd))
        }
        val caretPos = selStart + marker.length - 1
        applyTextChange(TextFieldValue(text = updatedText, selection = TextRange(caretPos)), forceSnapshot = true)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0x52101317))
            .clickable(onClick = { requestClose() })
            .padding(top = 46.dp, bottom = 24.dp, start = 26.dp, end = 26.dp)
            .imePadding(),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.92f)
                .clickable(enabled = false) {},
            color = editorBodyBg,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.6.dp, palette.inkBorder.copy(alpha = 0.88f)),
            shadowElevation = 14.dp
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // ===== 1. 素雅涂鸦风顶条（自动跟随浅色/深色主题）=====
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(headerBg)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            Box(Modifier.size(5.dp).clip(CircleShape).background(palette.accentCoral))
                            Box(Modifier.size(5.dp).clip(CircleShape).background(palette.accentMustard))
                            Box(Modifier.size(5.dp).clip(CircleShape).background(palette.accentMint))
                            Box(Modifier.size(5.dp).clip(CircleShape).background(palette.accentCobalt))
                        }

                        val badgeColor = if (isMarkdown) palette.accentCobalt else palette.accentMint
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(5.dp))
                                .background(badgeColor.copy(alpha = 0.16f))
                                .border(1.dp, badgeColor.copy(alpha = 0.55f), RoundedCornerShape(5.dp))
                                .padding(horizontal = 5.dp, vertical = 1.dp)
                        ) {
                            Text(
                                text = if (isMarkdown) "MD" else "TXT",
                                color = badgeColor,
                                fontSize = 8.5.sp,
                                fontWeight = FontWeight.ExtraBold,
                                fontFamily = FontFamily.Monospace
                            )
                        }

                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = file.name,
                                color = palette.inkPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (hasUnsavedChanges) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(palette.accentCoral)
                                )
                            }
                        }

                        EditorTopChip(
                            label = "关闭",
                            bg = palette.accentCoral.copy(alpha = 0.18f),
                            border = palette.accentCoral.copy(alpha = 0.72f),
                            textColor = palette.inkPrimary,
                            onClick = { requestClose() }
                        )
                    }

                    // 工具排：MD预览切换 / +批注 / 字号 / 撤回 / 保存
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 10.dp, end = 10.dp, bottom = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            if (isMarkdown) {
                                EditorTopChip(
                                    label = if (previewMode) "编辑" else "预览",
                                    bg = if (previewMode) palette.accentCobalt else chipNeutralBg,
                                    border = palette.accentCobalt.copy(alpha = 0.75f),
                                    textColor = if (previewMode) Color.White else palette.inkPrimary,
                                    onClick = { previewMode = !previewMode }
                                )
                            }
                            EditorTopChip(
                                label = "+批注",
                                bg = palette.accentMustard.copy(alpha = 0.22f),
                                border = palette.accentMustard.copy(alpha = 0.82f),
                                textColor = palette.inkPrimary,
                                onClick = { insertAnnotationAtCursor() }
                            )
                            EditorTopChip(
                                label = "A-",
                                bg = chipNeutralBg,
                                border = chipNeutralBorder,
                                textColor = palette.inkPrimary,
                                onClick = { fontSizeSp = (fontSizeSp - 1.5f).coerceAtLeast(11f) }
                            )
                            EditorTopChip(
                                label = "A+",
                                bg = chipNeutralBg,
                                border = chipNeutralBorder,
                                textColor = palette.inkPrimary,
                                onClick = { fontSizeSp = (fontSizeSp + 1.5f).coerceAtMost(20f) }
                            )
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            val canUndo = undoStack.isNotEmpty()
                            EditorTopChip(
                                label = "撤回",
                                bg = chipNeutralBg,
                                border = if (canUndo) palette.accentCobalt.copy(alpha = 0.7f) else chipNeutralBorder,
                                textColor = if (canUndo) palette.inkPrimary else palette.inkSecondary.copy(alpha = 0.45f),
                                enabled = canUndo,
                                onClick = { performUndo() }
                            )
                            EditorTopChip(
                                label = if (hasUnsavedChanges) "保存" else "已存",
                                bg = if (hasUnsavedChanges) palette.accentMint.copy(alpha = 0.24f) else chipNeutralBg,
                                border = if (hasUnsavedChanges) palette.accentMint else chipNeutralBorder,
                                textColor = palette.inkPrimary,
                                onClick = { scope.launch { persistNow(textValue.text) } }
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(1.2.dp)
                            .background(palette.divider)
                    )
                }

                // ===== 2. 纯净正文区（浅色纯白 #FFFFFF / 深色纯净素炭 #1C1F24，零涂鸦纹理）=====
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .background(editorBodyBg)
                ) {
                    when {
                        !loaded -> {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text("读取中…", color = editorMutedColor, fontSize = 12.sp)
                            }
                        }

                        loadError != null -> {
                            Column(
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .padding(20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(loadError ?: "无法读取", color = palette.accentCoral, fontSize = 12.sp)
                                EditorTopChip(
                                    label = "使用其他应用打开",
                                    bg = headerBg,
                                    border = palette.inkBorder,
                                    textColor = palette.inkPrimary,
                                    onClick = { onOpenWithSystem(file) }
                                )
                            }
                        }

                        previewMode && isMarkdown -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .verticalScroll(rememberScrollState())
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                MarkdownCleanPreview(
                                    markdown = textValue.text,
                                    baseFontSp = fontSizeSp,
                                    isDark = palette.isDark,
                                    textColor = editorTextColor,
                                    mutedColor = editorMutedColor,
                                    accentColor = palette.accentCobalt
                                )
                            }
                        }

                        else -> {
                            val scrollState = rememberScrollState()
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(editorBodyBg)
                                    .verticalScroll(scrollState)
                                    .padding(horizontal = 16.dp, vertical = 14.dp)
                            ) {
                                if (textValue.text.isEmpty()) {
                                    Text(
                                        text = "空白文档，点击此处直接开始输入或批注…",
                                        color = editorMutedColor.copy(alpha = 0.65f),
                                        fontSize = fontSizeSp.sp
                                    )
                                }
                                BasicTextField(
                                    value = textValue,
                                    onValueChange = { applyTextChange(it) },
                                    textStyle = TextStyle(
                                        color = editorTextColor,
                                        fontSize = fontSizeSp.sp,
                                        lineHeight = (fontSizeSp * 1.55f).sp,
                                        fontFamily = FontFamily.SansSerif
                                    ),
                                    cursorBrush = SolidColor(palette.accentCobalt),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                }

                // ===== 3. 底部状态栏（同步跟随深/浅主题）=====
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(palette.divider)
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(footerBg)
                        .padding(horizontal = 12.dp, vertical = 5.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val lineCount = remember(textValue.text) {
                        if (textValue.text.isEmpty()) 0 else textValue.text.count { it == '\n' } + 1
                    }
                    Text(
                        text = "${textValue.text.length} 字 · $lineCount 行 · $saveStatusText",
                        color = editorMutedColor,
                        fontSize = 9.5.sp,
                        fontFamily = FontFamily.Monospace
                    )
                    Text(
                        text = "外部打开 ↗",
                        color = palette.accentCobalt,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.clickable { onOpenWithSystem(file) }
                    )
                }
            }
        }
    }

    // 未保存改动关闭确认框（统一涂鸦OS 素雅涂鸦风弹窗）
    if (showUnsavedDialog) {
        TuyaSketchDialog(
            title = "有未保存的修改",
            onDismiss = { showUnsavedDialog = false },
            actions = {
                TuyaDialogActionButton("继续编辑", onClick = { showUnsavedDialog = false })
                Spacer(Modifier.width(6.dp))
                TuyaDialogActionButton(
                    text = "不保存关闭",
                    accent = palette.accentCoral,
                    onClick = {
                        showUnsavedDialog = false
                        onClose()
                    }
                )
                Spacer(Modifier.width(6.dp))
                TuyaDialogActionButton(
                    text = "保存并关闭",
                    accent = palette.accentMint,
                    filled = true,
                    onClick = {
                        showUnsavedDialog = false
                        scope.launch {
                            persistNow(textValue.text)
                            onClose()
                        }
                    }
                )
            }
        ) {
            Text(
                text = "「${file.name}」的修改或批注尚未保存，要如何处理？",
                color = palette.inkPrimary,
                fontSize = 12.sp,
                lineHeight = 17.sp
            )
        }
    }
}

@Composable
private fun EditorTopChip(
    label: String,
    bg: Color,
    border: Color,
    textColor: Color,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(7.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(7.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 7.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = textColor,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun MarkdownCleanPreview(
    markdown: String,
    baseFontSp: Float,
    isDark: Boolean,
    textColor: Color,
    mutedColor: Color,
    accentColor: Color
) {
    val lines = remember(markdown) { markdown.split('\n') }
    val quoteBg = if (isDark) Color(0xFF262B33) else Color(0xFFF7F8FA)
    val dividerColor = if (isDark) Color(0x2AF2EFE8) else Color(0x221A1D21)

    lines.forEach { rawLine ->
        val line = rawLine.trimEnd()
        when {
            line.isBlank() -> Spacer(Modifier.height(4.dp))
            line == "---" || line == "***" || line == "___" -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .height(1.dp)
                        .background(dividerColor)
                )
            }
            line.startsWith("### ") -> {
                Text(
                    text = parseInlineMarkdown(line.removePrefix("### "), isDark, accentColor),
                    color = textColor,
                    fontSize = (baseFontSp + 1.5f).sp,
                    fontWeight = FontWeight.Bold,
                    lineHeight = ((baseFontSp + 1.5f) * 1.45f).sp
                )
            }
            line.startsWith("## ") -> {
                Text(
                    text = parseInlineMarkdown(line.removePrefix("## "), isDark, accentColor),
                    color = textColor,
                    fontSize = (baseFontSp + 3.5f).sp,
                    fontWeight = FontWeight.ExtraBold,
                    lineHeight = ((baseFontSp + 3.5f) * 1.4f).sp,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
            line.startsWith("# ") -> {
                Text(
                    text = parseInlineMarkdown(line.removePrefix("# "), isDark, accentColor),
                    color = textColor,
                    fontSize = (baseFontSp + 5.5f).sp,
                    fontWeight = FontWeight.Black,
                    lineHeight = ((baseFontSp + 5.5f) * 1.35f).sp,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
            line.startsWith("> ") -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(quoteBg, RoundedCornerShape(4.dp))
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .width(3.dp)
                            .height(16.dp)
                            .background(accentColor, RoundedCornerShape(2.dp))
                    )
                    Text(
                        text = parseInlineMarkdown(line.removePrefix("> "), isDark, accentColor),
                        color = mutedColor,
                        fontSize = baseFontSp.sp,
                        lineHeight = (baseFontSp * 1.5f).sp
                    )
                }
            }
            line.trimStart().startsWith("- ") || line.trimStart().startsWith("* ") -> {
                val body = line.trimStart().drop(2)
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text("•", color = accentColor, fontSize = baseFontSp.sp, fontWeight = FontWeight.Bold)
                    Text(
                        text = parseInlineMarkdown(body, isDark, accentColor),
                        color = textColor,
                        fontSize = baseFontSp.sp,
                        lineHeight = (baseFontSp * 1.55f).sp,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            else -> {
                Text(
                    text = parseInlineMarkdown(line, isDark, accentColor),
                    color = textColor,
                    fontSize = baseFontSp.sp,
                    lineHeight = (baseFontSp * 1.55f).sp
                )
            }
        }
    }
}

private fun parseInlineMarkdown(text: String, isDark: Boolean, accentColor: Color): AnnotatedString = buildAnnotatedString {
    val codeBg = if (isDark) Color(0xFF2E3440) else Color(0xFFF1F3F5)
    val noteBg = if (isDark) Color(0xFF4A3B18) else Color(0xFFFFF3CD)
    val noteFg = if (isDark) Color(0xFFFDE68A) else Color(0xFF9A3412)

    var i = 0
    while (i < text.length) {
        when {
            text.startsWith("**", i) -> {
                val end = text.indexOf("**", i + 2)
                if (end > i + 2) {
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                        append(text.substring(i + 2, end))
                    }
                    i = end + 2
                } else {
                    append(text[i]); i++
                }
            }
            text[i] == '`' -> {
                val end = text.indexOf('`', i + 1)
                if (end > i + 1) {
                    withStyle(
                        SpanStyle(
                            fontFamily = FontFamily.Monospace,
                            background = codeBg,
                            color = accentColor
                        )
                    ) {
                        append(" ${text.substring(i + 1, end)} ")
                    }
                    i = end + 1
                } else {
                    append(text[i]); i++
                }
            }
            text.startsWith("【批注：", i) -> {
                val end = text.indexOf('】', i + 4)
                if (end > i + 3) {
                    withStyle(
                        SpanStyle(
                            background = noteBg,
                            color = noteFg,
                            fontWeight = FontWeight.SemiBold,
                            fontStyle = FontStyle.Normal
                        )
                    ) {
                        append(text.substring(i, end + 1))
                    }
                    i = end + 1
                } else {
                    append(text[i]); i++
                }
            }
            else -> {
                append(text[i]); i++
            }
        }
    }
}
