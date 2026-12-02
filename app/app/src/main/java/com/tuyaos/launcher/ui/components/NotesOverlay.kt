package com.tuyaos.launcher.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tuyaos.launcher.R
import com.tuyaos.launcher.data.NoteItem
import com.tuyaos.launcher.data.NotesRepository
import com.tuyaos.launcher.ui.theme.LocalTuyaPalette
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

/**
 * 内置「备忘录」（左栏「工作生活」区第一个内置应用）：
 * - 列表 → 点一条进入编辑；「+ 新建」直接落笔
 * - 编辑时自动保存（停笔 500ms 落盘，关闭时立即落盘），支持多步撤回与删除确认
 * - 数据是 files/Notes/ 下的真实文本文件，不依赖权限，覆盖更新后原样保留
 * - 窗口沿用统一的涂鸦浮窗外壳，正文区纯色无纹理
 */
@Composable
fun NotesOverlay(repo: NotesRepository, onClose: () -> Unit) {
    val notes by repo.notes.collectAsState()
    var editingId by remember { mutableStateOf<String?>(null) }
    var pendingDelete by remember { mutableStateOf<NoteItem?>(null) }

    LaunchedEffect(Unit) { repo.refresh() }
    // 从编辑器回到列表时刷新标题、摘要与排序
    LaunchedEffect(editingId) { if (editingId == null) repo.refresh() }

    BackHandler(enabled = pendingDelete != null) { pendingDelete = null }

    val id = editingId
    if (id == null) {
        NotesListWindow(
            notes = notes,
            onClose = onClose,
            onOpen = { editingId = it.id },
            onCreate = { editingId = repo.newId() },
            onLongPress = { pendingDelete = it }
        )
    } else {
        NoteEditorWindow(
            noteId = id,
            repo = repo,
            isNew = notes.none { it.id == id },
            onBack = { editingId = null }
        )
    }

    pendingDelete?.let { note ->
        val palette = LocalTuyaPalette.current
        val scope = rememberCoroutineScope()
        TuyaSketchDialog(
            title = "删除这条备忘录？",
            onDismiss = { pendingDelete = null },
            actions = {
                TuyaDialogActionButton("取消", onClick = { pendingDelete = null })
                Spacer(Modifier.width(6.dp))
                TuyaDialogActionButton(
                    text = "删除",
                    accent = palette.accentCoral,
                    filled = true,
                    onClick = {
                        pendingDelete = null
                        scope.launch {
                            repo.delete(note.id)
                            repo.refresh()
                        }
                    }
                )
            }
        ) {
            Text(
                text = "「${note.title}」将被永久删除，无法恢复。",
                color = palette.inkPrimary,
                fontSize = 12.sp,
                lineHeight = 17.sp
            )
        }
    }
}

@Composable
private fun NotesListWindow(
    notes: List<NoteItem>,
    onClose: () -> Unit,
    onOpen: (NoteItem) -> Unit,
    onCreate: () -> Unit,
    onLongPress: (NoteItem) -> Unit
) {
    val palette = LocalTuyaPalette.current
    val colors = TuyaWindowColors.current()

    TuyaFloatingWindow(
        title = "备忘录",
        badge = "内置",
        badgeColor = palette.accentMustard,
        onDismiss = onClose,
        headerActions = {
            TuyaWindowChip(
                label = "+ 新建",
                bg = palette.accentMustard.copy(alpha = 0.22f),
                border = palette.accentMustard.copy(alpha = 0.82f),
                textColor = palette.inkPrimary,
                onClick = onCreate
            )
            Spacer(Modifier.width(5.dp))
            TuyaWindowChip(
                label = "关闭",
                bg = palette.accentCoral.copy(alpha = 0.18f),
                border = palette.accentCoral.copy(alpha = 0.72f),
                textColor = palette.inkPrimary,
                onClick = onClose
            )
        },
        footer = {
            TuyaFooterText("${notes.size} 条 · 自动保存 · 覆盖更新不丢失")
            TuyaFooterNote("点按打开 · 长按删除")
        }
    ) {
        if (notes.isEmpty()) {
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_tuya_notes),
                    contentDescription = null,
                    modifier = Modifier.size(72.dp)
                )
                Text("还没有备忘录", color = colors.text, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Text("点右上角「+ 新建」开始记录", color = colors.muted, fontSize = 11.sp)
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 4.dp)
            ) {
                items(notes, key = { it.id }) { note ->
                    NoteRow(note = note, onClick = { onOpen(note) }, onLongClick = { onLongPress(note) })
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun NoteRow(note: NoteItem, onClick: () -> Unit, onLongClick: () -> Unit) {
    val palette = LocalTuyaPalette.current
    val colors = TuyaWindowColors.current()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(colors.cardBg)
            .border(1.dp, colors.divider, RoundedCornerShape(10.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 11.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(palette.accentMustard)
        )
        Spacer(Modifier.width(9.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = note.title,
                color = colors.text,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (note.preview.isNotEmpty()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = note.preview,
                    color = colors.muted,
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.height(3.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = NotesRepository.formatDateTime(note.updatedAt) + " 更新",
                    color = colors.muted.copy(alpha = 0.85f),
                    fontSize = 9.5.sp,
                    fontFamily = FontFamily.Monospace
                )
                Text(
                    text = "${note.charCount} 字",
                    color = colors.muted.copy(alpha = 0.85f),
                    fontSize = 9.5.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
        }
        Spacer(Modifier.width(4.dp))
        Text("›", color = colors.muted, fontSize = 17.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun NoteEditorWindow(
    noteId: String,
    repo: NotesRepository,
    isNew: Boolean,
    onBack: () -> Unit
) {
    val palette = LocalTuyaPalette.current
    val colors = TuyaWindowColors.current()
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    val focusRequester = remember(noteId) { FocusRequester() }

    var text by remember(noteId) { mutableStateOf(TextFieldValue("")) }
    var loaded by remember(noteId) { mutableStateOf(false) }
    var fileExists by remember(noteId) { mutableStateOf(!isNew) }
    var lastSaved by remember(noteId) { mutableStateOf("") }
    var status by remember(noteId) { mutableStateOf(if (isNew) "新备忘录" else "已加载") }
    var closing by remember(noteId) { mutableStateOf(false) }
    var confirmDelete by remember(noteId) { mutableStateOf(false) }

    // 多步撤回栈（最多保留 50 步快照）
    val undoStack = remember(noteId) { mutableStateListOf<TextFieldValue>() }
    var lastSnapshotMs by remember(noteId) { mutableLongStateOf(0L) }

    val dirty = loaded && text.text != lastSaved
    val derivedTitle = text.text.lines().firstOrNull { it.isNotBlank() }?.trim().orEmpty()

    LaunchedEffect(noteId) {
        val content = repo.read(noteId)
        text = TextFieldValue(content, selection = TextRange(content.length))
        lastSaved = content
        loaded = true
    }

    // 新建时直接落笔：拉起键盘
    LaunchedEffect(loaded) {
        if (loaded && isNew) {
            focusRequester.requestFocus()
            keyboard?.show()
        }
    }

    // 自动保存：停笔 500ms 落盘
    LaunchedEffect(text.text) {
        if (!loaded || closing || text.text == lastSaved) return@LaunchedEffect
        delay(500L)
        if (closing) return@LaunchedEffect
        repo.write(noteId, text.text)
        lastSaved = text.text
        fileExists = true
        status = "已自动保存 " + SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
    }

    fun requestClose() {
        if (closing) return
        closing = true
        val content = text.text
        keyboard?.hide()
        scope.launch {
            when {
                // 一直是空白的备忘录不留壳文件
                content.isBlank() && fileExists -> {
                    repo.delete(noteId)
                    fileExists = false
                }
                content.isNotBlank() && content != lastSaved -> repo.write(noteId, content)
            }
            repo.refresh()
            onBack()
        }
    }

    BackHandler(enabled = true) { requestClose() }

    fun pushUndoSnapshot(prev: TextFieldValue, force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && undoStack.isNotEmpty() && now - lastSnapshotMs < 650L &&
            abs(prev.text.length - undoStack.last().text.length) < 6
        ) {
            return
        }
        if (undoStack.lastOrNull()?.text != prev.text) {
            undoStack.add(prev)
            if (undoStack.size > 50) undoStack.removeAt(0)
            lastSnapshotMs = now
        }
    }

    fun performUndo() {
        if (undoStack.isEmpty()) return
        val prev = undoStack.removeAt(undoStack.lastIndex)
        text = TextFieldValue(prev.text, selection = TextRange(prev.text.length))
        status = "已撤回"
    }

    TuyaFloatingWindow(
        title = derivedTitle.ifBlank { if (isNew) "新建备忘录" else "备忘录" }.take(24),
        badge = "备忘录",
        badgeColor = palette.accentMustard,
        onDismiss = { requestClose() },
        titleTrailing = {
            if (dirty) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(palette.accentCoral)
                )
            }
        },
        headerActions = {
            if (fileExists) {
                TuyaWindowChip(
                    label = "删除",
                    bg = palette.accentCoral.copy(alpha = 0.18f),
                    border = palette.accentCoral.copy(alpha = 0.72f),
                    textColor = palette.inkPrimary,
                    onClick = { confirmDelete = true }
                )
                Spacer(Modifier.width(5.dp))
            }
            TuyaWindowChip(
                label = "完成",
                bg = palette.accentMint.copy(alpha = 0.24f),
                border = palette.accentMint,
                textColor = palette.inkPrimary,
                onClick = { requestClose() }
            )
        },
        toolbar = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                val canUndo = undoStack.isNotEmpty()
                TuyaWindowChip(
                    label = "撤回",
                    bg = colors.chipBg,
                    border = if (canUndo) palette.accentCobalt.copy(alpha = 0.7f) else colors.chipBorder,
                    textColor = if (canUndo) palette.inkPrimary else colors.muted.copy(alpha = 0.45f),
                    enabled = canUndo,
                    onClick = { performUndo() }
                )
            }
            Text(
                text = status,
                color = colors.muted,
                fontSize = 9.5.sp,
                fontFamily = FontFamily.Monospace,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        footer = {
            TuyaFooterText("${text.text.length} 字 · ${text.text.count { it == '\n' } + if (text.text.isEmpty()) 0 else 1} 行 · 自动保存")
            TuyaFooterNote("第一行 = 标题")
        }
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) { focusRequester.requestFocus() }
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            if (text.text.isEmpty()) {
                Text(
                    text = "写点什么…\n第一行会作为标题",
                    color = colors.muted.copy(alpha = 0.6f),
                    fontSize = 14.sp,
                    lineHeight = 22.sp
                )
            }
            BasicTextField(
                value = text,
                onValueChange = { next ->
                    if (next.text != text.text) {
                        pushUndoSnapshot(text)
                        status = "编辑中…"
                    }
                    text = next
                },
                textStyle = TextStyle(
                    color = colors.text,
                    fontSize = 14.sp,
                    lineHeight = 22.sp,
                    fontFamily = FontFamily.SansSerif
                ),
                cursorBrush = SolidColor(palette.accentCobalt),
                modifier = Modifier
                    .fillMaxSize()
                    .focusRequester(focusRequester)
            )
        }
    }

    if (confirmDelete) {
        TuyaSketchDialog(
            title = "删除这条备忘录？",
            onDismiss = { confirmDelete = false },
            actions = {
                TuyaDialogActionButton("取消", onClick = { confirmDelete = false })
                Spacer(Modifier.width(6.dp))
                TuyaDialogActionButton(
                    text = "删除",
                    accent = palette.accentCoral,
                    filled = true,
                    onClick = {
                        confirmDelete = false
                        closing = true
                        keyboard?.hide()
                        scope.launch {
                            repo.delete(noteId)
                            repo.refresh()
                            onBack()
                        }
                    }
                )
            }
        ) {
            Text(
                text = "「${derivedTitle.ifBlank { "无标题" }}」将被永久删除，无法恢复。",
                color = palette.inkPrimary,
                fontSize = 12.sp,
                lineHeight = 17.sp
            )
        }
    }
}
