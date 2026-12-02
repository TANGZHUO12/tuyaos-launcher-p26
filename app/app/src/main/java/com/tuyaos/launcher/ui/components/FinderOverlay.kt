package com.tuyaos.launcher.ui.components

import android.os.Environment
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tuyaos.launcher.R
import com.tuyaos.launcher.data.DesktopRepository
import com.tuyaos.launcher.data.FileKind
import com.tuyaos.launcher.data.FileTypes
import com.tuyaos.launcher.data.UsbDriveInfo
import com.tuyaos.launcher.ui.theme.LocalTuyaPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class ClipboardOp { COPY, CUT }

private data class ClipboardFile(
    val file: File,
    val op: ClipboardOp
)

/**
 * 涂鸦OS 内置「访达」文件管理器（右侧 Dock 第 2 位，纯触屏）：
 * - 完整 前进 / 后退 / 上级 历史导航栈 + 左侧快捷书签（含已插入的 U 盘）
 * - 点按按类型分流：MD/TXT → 浮窗编辑器；PDF / 图片 → 浮窗浏览；APK → 系统安装器；其它 → 外部打开
 * - 长按菜单支持直接「放到桌面（复制）」「移动到桌面」把真实文件/文件夹放进 /TuyaOS/Desktop
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FinderOverlay(
    initialPath: String,
    desktopRootDir: File,
    hasAllFilesAccess: Boolean,
    drives: List<UsbDriveInfo>,
    addToDesktopMode: Boolean = false,
    onRequestFilePermission: () -> Unit,
    onOpenTextPreview: (File) -> Unit,
    onOpenPdf: (File) -> Unit,
    onOpenImage: (File) -> Unit,
    onInstallApk: (File) -> Unit,
    onOpenWithSystem: (File) -> Unit,
    onCopyToDesktop: suspend (File) -> Boolean,
    onMoveToDesktop: suspend (File) -> Boolean,
    onPinToDesktop: (File) -> Unit,
    onClose: () -> Unit
) {
    val palette = LocalTuyaPalette.current
    val scope = rememberCoroutineScope()
    val extRoot = remember { Environment.getExternalStorageDirectory() }

    val history = remember { mutableStateListOf(initialPath) }
    var historyIndex by remember { mutableIntStateOf(0) }
    var reloadTick by remember { mutableIntStateOf(0) }
    var files by remember { mutableStateOf<List<File>>(emptyList()) }
    var unreadable by remember { mutableStateOf(false) }
    var clipboard by remember { mutableStateOf<ClipboardFile?>(null) }
    var statusToast by remember { mutableStateOf<String?>(null) }

    var showNewFolderDialog by remember { mutableStateOf(false) }
    var showNewDocDialog by remember { mutableStateOf(false) }
    var renamingFile by remember { mutableStateOf<File?>(null) }

    val currentPath = history.getOrElse(historyIndex) { desktopRootDir.absolutePath }
    val currentDir = remember(currentPath) { File(currentPath) }
    val isInsideDesktopDir = remember(currentPath, desktopRootDir) {
        runCatching { currentDir.canonicalPath == desktopRootDir.canonicalPath }.getOrDefault(false)
    }

    fun navigateTo(path: String) {
        if (path == currentPath) return
        while (history.size > historyIndex + 1) {
            history.removeAt(history.lastIndex)
        }
        history.add(path)
        historyIndex = history.lastIndex
    }

    fun goBack() {
        if (historyIndex > 0) historyIndex--
    }

    fun goForward() {
        if (historyIndex < history.lastIndex) historyIndex++
    }

    fun goUp() {
        val parent = currentDir.parentFile ?: return
        navigateTo(parent.absolutePath)
    }

    // 读取当前目录；U 盘被拔出时目录会消失，给出明确提示而不是显示「空文件夹」
    LaunchedEffect(currentPath, reloadTick, drives) {
        val result = withContext(Dispatchers.IO) {
            if (!currentDir.exists()) return@withContext null
            currentDir.listFiles()?.toList()
                ?.filter { !it.name.startsWith(".") }
                ?.sortedWith(compareByDescending<File> { it.isDirectory }.thenBy { it.name.lowercase() })
        }
        unreadable = result == null
        files = result.orEmpty()
    }

    LaunchedEffect(statusToast) {
        if (statusToast != null) {
            delay(2200L)
            statusToast = null
        }
    }

    val bookmarks = remember(desktopRootDir, extRoot, drives) {
        buildList {
            add("涂鸦桌面" to desktopRootDir.absolutePath)
            add("内部存储" to extRoot.absolutePath)
            drives.forEach { d -> add(d.label to d.path) }
            add("下载" to File(extRoot, "Download").absolutePath)
            add("文档" to File(extRoot, "Documents").absolutePath)
            add("图片" to File(extRoot, "Pictures").absolutePath)
            add("相机" to File(extRoot, "DCIM").absolutePath)
        }
    }

    val displayPath = remember(currentPath, drives) {
        var p = currentPath
        drives.sortedByDescending { it.path.length }.forEach { d ->
            if (p == d.path || p.startsWith(d.path + "/")) p = p.replace(d.path, d.label)
        }
        p.replace(extRoot.absolutePath, "内部存储")
    }

    fun openEntry(file: File) {
        when (FileTypes.kindOf(file)) {
            FileKind.FOLDER -> navigateTo(file.absolutePath)
            FileKind.TEXT -> if (FileTypes.isEditableTextFile(file)) onOpenTextPreview(file) else onOpenWithSystem(file)
            FileKind.PDF -> onOpenPdf(file)
            FileKind.IMAGE -> onOpenImage(file)
            FileKind.APK -> onInstallApk(file)
            FileKind.OTHER -> onOpenWithSystem(file)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.inkPrimary.copy(alpha = 0.22f))
            .clickable(onClick = onClose)
            .padding(top = 42.dp, bottom = 14.dp, start = 14.dp, end = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .clickable(enabled = false) {},
            color = palette.surfaceCard,
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.5.dp, palette.inkBorder.copy(alpha = 0.82f)),
            shadowElevation = 10.dp
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // 访达顶部工具条：前进 / 后退 / 上级 / 路径 / 新建目录 / 新建文档 / 粘贴 / 关闭
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.surfaceBar)
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic_tuya_finder),
                        contentDescription = null,
                        modifier = Modifier.size(22.dp)
                    )
                    Text("访达", color = palette.inkPrimary, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold)

                    NavButton("←", enabled = historyIndex > 0) { goBack() }
                    NavButton("→", enabled = historyIndex < history.lastIndex) { goForward() }
                    NavButton("↑", enabled = currentDir.parentFile?.canRead() == true) { goUp() }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(7.dp))
                            .background(palette.inkPrimary.copy(alpha = 0.06f))
                            .border(1.dp, palette.divider, RoundedCornerShape(7.dp))
                            .padding(horizontal = 7.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = displayPath,
                            color = palette.inkSecondary,
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    SmallGraffitiChip("+目录", palette.accentMustard) { showNewFolderDialog = true }
                    SmallGraffitiChip("+文档", palette.accentMint) { showNewDocDialog = true }

                    clipboard?.let { clip ->
                        SmallGraffitiChip("粘贴", palette.accentCobalt) {
                            scope.launch {
                                val ok = withContext(Dispatchers.IO) {
                                    runCatching {
                                        val dst = File(currentDir, clip.file.name)
                                        if (clip.op == ClipboardOp.COPY) {
                                            if (clip.file.isDirectory) clip.file.copyRecursively(dst, overwrite = true)
                                            else clip.file.copyTo(dst, overwrite = true)
                                            true
                                        } else {
                                            clip.file.renameTo(dst)
                                        }
                                    }.getOrDefault(false)
                                }
                                if (ok) {
                                    if (clip.op == ClipboardOp.CUT) clipboard = null
                                    statusToast = "已粘贴到当前目录"
                                    reloadTick++
                                } else {
                                    statusToast = "粘贴失败，请检查文件权限"
                                }
                            }
                        }
                    }

                    SmallGraffitiChip("关闭", palette.accentCoral, onClose)
                }

                if (!hasAllFilesAccess) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(palette.accentCoral.copy(alpha = 0.14f))
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "需授予「所有文件访问权限」才能完整浏览下载、文档、内部存储与 U 盘",
                            color = palette.inkPrimary,
                            fontSize = 10.sp,
                            modifier = Modifier.weight(1f)
                        )
                        SmallGraffitiChip("去授权", palette.accentCoral, onRequestFilePermission)
                    }
                }

                // 主体区：快捷侧栏 + 目录列表
                Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    Column(
                        modifier = Modifier
                            .width(96.dp)
                            .fillMaxHeight()
                            .background(palette.inkPrimary.copy(alpha = 0.035f))
                            .padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text("常用位置", color = palette.inkSecondary, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
                        bookmarks.forEach { (title, path) ->
                            val selected = currentPath == path
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (selected) palette.accentCobalt.copy(alpha = 0.18f) else palette.surfaceCard.copy(alpha = 0f))
                                    .clickable { navigateTo(path) }
                                    .padding(horizontal = 7.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = title,
                                    color = if (selected) palette.accentCobalt else palette.inkPrimary,
                                    fontSize = 11.sp,
                                    fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.Medium,
                                    maxLines = 1
                                )
                            }
                        }
                    }

                    Box(Modifier.width(1.dp).fillMaxHeight().background(palette.divider))

                    Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                        if (unreadable) {
                            Column(
                                modifier = Modifier.align(Alignment.Center).padding(20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "这个位置读不到（U 盘可能已拔出，或没有访问权限）",
                                    color = palette.accentCoral,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (historyIndex > 0) {
                                        SmallGraffitiChip("返回上一级", palette.accentCobalt) { goBack() }
                                    }
                                    if (!hasAllFilesAccess) {
                                        SmallGraffitiChip("去授权", palette.accentCoral, onRequestFilePermission)
                                    }
                                }
                            }
                        } else if (files.isEmpty()) {
                            Box(modifier = Modifier.align(Alignment.Center)) {
                                Text("空文件夹", color = palette.inkSecondary, fontSize = 12.sp)
                            }
                        } else {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                items(files, key = { it.absolutePath }) { file ->
                                    var menuOpen by remember(file.absolutePath) { mutableStateOf(false) }
                                    val kind = remember(file.absolutePath) { FileTypes.kindOf(file) }
                                    val isEditableDoc = kind == FileKind.TEXT && FileTypes.isEditableTextFile(file)
                                    Box {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(palette.surfaceElevated.copy(alpha = 0.65f))
                                                .border(1.dp, palette.divider, RoundedCornerShape(10.dp))
                                                .combinedClickable(
                                                    onClick = { openEntry(file) },
                                                    onLongClick = { menuOpen = true }
                                                )
                                                .padding(horizontal = 10.dp, vertical = 7.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Image(
                                                painter = painterResource(tuyaIconFor(kind)),
                                                contentDescription = null,
                                                modifier = Modifier.size(30.dp)
                                            )
                                            Spacer(Modifier.width(9.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = file.name,
                                                    color = palette.inkPrimary,
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                val typeLabel = when (kind) {
                                                    FileKind.FOLDER -> "文件夹"
                                                    FileKind.TEXT -> "文本"
                                                    FileKind.PDF -> "PDF 文档"
                                                    FileKind.IMAGE -> "图片"
                                                    FileKind.APK -> "安装包"
                                                    FileKind.OTHER -> "文件"
                                                }
                                                val meta = if (file.isDirectory) {
                                                    "$typeLabel · ${formatDate(file.lastModified())}"
                                                } else {
                                                    "$typeLabel · ${DesktopRepository.formatFileSize(file.length())} · ${formatDate(file.lastModified())}"
                                                }
                                                Text(meta, color = palette.inkSecondary, fontSize = 9.5.sp)
                                            }
                                            if (addToDesktopMode && !isInsideDesktopDir) {
                                                Box(
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(7.dp))
                                                        .background(palette.accentCobalt.copy(alpha = 0.16f))
                                                        .border(1.dp, palette.accentCobalt.copy(alpha = 0.7f), RoundedCornerShape(7.dp))
                                                        .clickable {
                                                            scope.launch {
                                                                val ok = onCopyToDesktop(file)
                                                                statusToast = if (ok) "已复制真实文件到涂鸦桌面" else "复制失败"
                                                            }
                                                        }
                                                        .padding(horizontal = 7.dp, vertical = 3.dp)
                                                ) {
                                                    Text(
                                                        text = "+桌面",
                                                        color = palette.accentCobalt,
                                                        fontSize = 9.5.sp,
                                                        fontWeight = FontWeight.Bold
                                                    )
                                                }
                                                Spacer(Modifier.width(4.dp))
                                            }
                                            if (file.isDirectory) {
                                                Text("›", color = palette.inkSecondary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                                            }
                                        }

                                        DropdownMenu(
                                            expanded = menuOpen,
                                            onDismissRequest = { menuOpen = false },
                                            modifier = Modifier.background(palette.surfaceCard)
                                        ) {
                                            if (!isInsideDesktopDir) {
                                                DropdownMenuItem(
                                                    text = { Text("放到桌面（复制真实文件）", color = palette.accentCobalt, fontSize = 12.sp, fontWeight = FontWeight.Bold) },
                                                    onClick = {
                                                        menuOpen = false
                                                        scope.launch {
                                                            val ok = onCopyToDesktop(file)
                                                            statusToast = if (ok) "已复制到涂鸦桌面" else "复制失败"
                                                        }
                                                    }
                                                )
                                                DropdownMenuItem(
                                                    text = { Text("移动到桌面", color = palette.accentMint, fontSize = 12.sp, fontWeight = FontWeight.Bold) },
                                                    onClick = {
                                                        menuOpen = false
                                                        scope.launch {
                                                            val ok = onMoveToDesktop(file)
                                                            if (ok) {
                                                                statusToast = "已移动到涂鸦桌面"
                                                                reloadTick++
                                                            } else {
                                                                statusToast = "移动失败"
                                                            }
                                                        }
                                                    }
                                                )
                                                DropdownMenuItem(
                                                    text = { Text("创建桌面快捷方式", color = palette.inkSecondary, fontSize = 11.sp) },
                                                    onClick = {
                                                        menuOpen = false
                                                        onPinToDesktop(file)
                                                        statusToast = "已创建桌面快捷方式"
                                                    }
                                                )
                                            }
                                            if (!file.isDirectory) {
                                                DropdownMenuItem(
                                                    text = {
                                                        Text(
                                                            primaryActionLabel(kind),
                                                            color = palette.inkPrimary,
                                                            fontSize = 12.sp,
                                                            fontWeight = FontWeight.Bold
                                                        )
                                                    },
                                                    onClick = { menuOpen = false; openEntry(file) }
                                                )
                                                DropdownMenuItem(
                                                    text = { Text("使用其他应用打开", color = palette.inkPrimary, fontSize = 12.sp) },
                                                    onClick = { menuOpen = false; onOpenWithSystem(file) }
                                                )
                                            }
                                            DropdownMenuItem(
                                                text = { Text("复制", color = palette.inkPrimary, fontSize = 12.sp) },
                                                onClick = {
                                                    menuOpen = false
                                                    clipboard = ClipboardFile(file, ClipboardOp.COPY)
                                                    statusToast = "已复制：${file.name}"
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = { Text("剪切", color = palette.inkPrimary, fontSize = 12.sp) },
                                                onClick = {
                                                    menuOpen = false
                                                    clipboard = ClipboardFile(file, ClipboardOp.CUT)
                                                    statusToast = "已剪切：${file.name}"
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = { Text("重命名", color = palette.inkPrimary, fontSize = 12.sp) },
                                                onClick = { menuOpen = false; renamingFile = file }
                                            )
                                            DropdownMenuItem(
                                                text = { Text("删除", color = palette.accentCoral, fontSize = 12.sp) },
                                                onClick = {
                                                    menuOpen = false
                                                    scope.launch {
                                                        val ok = withContext(Dispatchers.IO) {
                                                            runCatching { file.deleteRecursively() }.getOrDefault(false)
                                                        }
                                                        statusToast = if (ok) "已删除 ${file.name}" else "删除失败"
                                                        reloadTick++
                                                    }
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        statusToast?.let { msg ->
                            Surface(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(bottom = 10.dp),
                                color = palette.inkPrimary,
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text(
                                    text = msg,
                                    color = palette.paperBg,
                                    fontSize = 11.sp,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showNewFolderDialog) {
        TextInputDialog(
            title = "在当前目录新建文件夹",
            initial = "",
            placeholder = "输入目录名称",
            onDismiss = { showNewFolderDialog = false },
            onConfirm = { name ->
                showNewFolderDialog = false
                scope.launch {
                    val ok = withContext(Dispatchers.IO) {
                        runCatching { File(currentDir, name).mkdirs() }.getOrDefault(false)
                    }
                    statusToast = if (ok) "已创建文件夹 $name" else "创建失败"
                    reloadTick++
                }
            }
        )
    }

    if (showNewDocDialog) {
        CreateDocDialog(
            onDismiss = { showNewDocDialog = false },
            onConfirm = { name, ext ->
                showNewDocDialog = false
                scope.launch {
                    val lower = name.lowercase()
                    val finalName = if (lower.endsWith(".md") || lower.endsWith(".txt")) name else "$name.$ext"
                    val target = File(currentDir, finalName)
                    val created = withContext(Dispatchers.IO) {
                        runCatching {
                            if (!target.exists()) target.writeText("", Charsets.UTF_8)
                            target
                        }.getOrNull()
                    }
                    if (created != null) {
                        reloadTick++
                        onOpenTextPreview(created)
                    } else {
                        statusToast = "创建失败"
                    }
                }
            }
        )
    }

    renamingFile?.let { target ->
        TextInputDialog(
            title = "重命名",
            initial = target.name,
            placeholder = "新名称",
            onDismiss = { renamingFile = null },
            onConfirm = { newName ->
                renamingFile = null
                scope.launch {
                    val ok = withContext(Dispatchers.IO) {
                        runCatching { target.renameTo(File(target.parentFile, newName)) }.getOrDefault(false)
                    }
                    statusToast = if (ok) "已重命名为 $newName" else "重命名失败"
                    reloadTick++
                }
            }
        )
    }
}

@Composable
private fun NavButton(symbol: String, enabled: Boolean, onClick: () -> Unit) {
    val palette = LocalTuyaPalette.current
    Box(
        modifier = Modifier
            .size(32.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(palette.inkPrimary.copy(alpha = if (enabled) 0.08f else 0.03f))
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = symbol,
            color = if (enabled) palette.inkPrimary else palette.inkSecondary.copy(alpha = 0.35f),
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

private fun formatDate(ms: Long): String =
    SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(ms))
