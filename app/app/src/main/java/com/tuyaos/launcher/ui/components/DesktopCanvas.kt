package com.tuyaos.launcher.ui.components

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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tuyaos.launcher.R
import com.tuyaos.launcher.data.DesktopItem
import com.tuyaos.launcher.data.FileKind
import com.tuyaos.launcher.data.FileTypes
import com.tuyaos.launcher.data.ImageLoader
import com.tuyaos.launcher.ui.theme.LocalTuyaPalette
import com.tuyaos.launcher.ui.theme.TuyaPalette
import java.io.File

/** 各类条目在桌面 / 访达里用的涂鸦图标 */
fun tuyaIconFor(kind: FileKind): Int = when (kind) {
    FileKind.FOLDER -> R.drawable.ic_tuya_folder
    FileKind.TEXT -> R.drawable.ic_tuya_file
    FileKind.PDF -> R.drawable.ic_tuya_pdf
    FileKind.IMAGE -> R.drawable.ic_tuya_image
    FileKind.APK -> R.drawable.ic_tuya_apk
    FileKind.OTHER -> R.drawable.ic_tuya_file
}

/** 桌面 / 访达点按一个文件时，按类型给出的主操作名 */
fun primaryActionLabel(kind: FileKind): String = when (kind) {
    FileKind.FOLDER -> "在访达中打开"
    FileKind.TEXT -> "浮窗预览 / 批注"
    FileKind.PDF -> "浮窗浏览"
    FileKind.IMAGE -> "浮窗浏览"
    FileKind.APK -> "安装"
    FileKind.OTHER -> "打开文件"
}

/**
 * 中间涂鸦OS文件桌面（纯触屏）：
 * - 严格 4 列规范网格自动整理对齐，绝不散乱偏移
 * - 直接存放真实文件夹与真实文件（/storage/emulated/0/TuyaOS/Desktop），同时兼容旧快捷方式
 * - 插入的 U 盘固定出现在第一格，拔掉即消失，不参与排序
 * - 点按按类型分流：MD/TXT → 浮窗编辑器；PDF / 图片 → 浮窗浏览；APK → 系统安装器；其它 → 外部打开
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DesktopCanvas(
    items: List<DesktopItem>,
    showStorageHint: Boolean,
    onRequestFilePermission: () -> Unit,
    onOpenFolder: (String) -> Unit,
    onOpenFile: (DesktopItem) -> Unit,
    onOpenFileExternal: (DesktopItem) -> Unit,
    onCreateFolder: (String) -> Unit,
    onCreateDocument: (String, String) -> Unit, // (name, ext: "md"|"txt")
    onOpenFinderToAdd: () -> Unit,
    onRenameItem: (DesktopItem, String) -> Unit,
    onRemoveItem: (DesktopItem, Boolean) -> Unit,
    onMoveItem: (Int, Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalTuyaPalette.current
    var showCreateFolderDialog by remember { mutableStateOf(false) }
    var showCreateDocDialog by remember { mutableStateOf(false) }
    var renamingItem by remember { mutableStateOf<DesktopItem?>(null) }
    var desktopBlankMenu by remember { mutableStateOf(false) }

    val drives = items.filter { it.isDrive }
    val files = items.filterNot { it.isDrive }

    Column(
        modifier = modifier
            .fillMaxSize()
            .combinedClickable(
                interactionSource = null,
                indication = null,
                onClick = {},
                onLongClick = { desktopBlankMenu = true }
            )
    ) {
        if (showStorageHint) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.Center
            ) {
                SmallGraffitiChip("桌面目录需授权后查看 · 去授权", palette.accentCoral, onRequestFilePermission)
            }
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp)
        ) {
            if (items.isNotEmpty()) {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(4),
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(bottom = 42.dp),
                    contentPadding = PaddingValues(6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    itemsIndexed(drives, key = { _, it -> it.id }) { _, item ->
                        DesktopGridCell(
                            item = item,
                            orderIndex = -1,
                            orderCount = 0,
                            onOpen = {
                                if (item.driveReadable) onOpenFolder(item.path) else onRequestFilePermission()
                            },
                            onOpenExternal = onOpenFileExternal,
                            onRename = { renamingItem = it },
                            onMove = { _, _ -> },
                            onRemove = { _, _ -> }
                        )
                    }
                    itemsIndexed(files, key = { _, it -> it.id }) { index, item ->
                        DesktopGridCell(
                            item = item,
                            orderIndex = index,
                            orderCount = files.size,
                            onOpen = { if (item.isDirectory) onOpenFolder(item.path) else onOpenFile(item) },
                            onOpenExternal = onOpenFileExternal,
                            onRename = { renamingItem = it },
                            onMove = onMoveItem,
                            onRemove = onRemoveItem
                        )
                    }
                }
            }

            // 底部清爽工具栏：新建文件夹 / 新建文档 / 直接从访达复制真实文件到桌面
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SmallGraffitiChip("+ 文件夹", palette.accentMustard) { showCreateFolderDialog = true }
                SmallGraffitiChip("+ 文档", palette.accentMint) { showCreateDocDialog = true }
                SmallGraffitiChip("从访达添加", palette.accentCobalt) { onOpenFinderToAdd() }
            }

            Box(modifier = Modifier.align(Alignment.Center)) {
                DropdownMenu(
                    expanded = desktopBlankMenu,
                    onDismissRequest = { desktopBlankMenu = false },
                    modifier = Modifier.background(palette.surfaceCard)
                ) {
                    DropdownMenuItem(
                        text = { Text("新建文件夹", color = palette.inkPrimary, fontSize = 12.sp) },
                        onClick = { desktopBlankMenu = false; showCreateFolderDialog = true }
                    )
                    DropdownMenuItem(
                        text = { Text("新建文档 (.md / .txt)", color = palette.accentMint, fontSize = 12.sp) },
                        onClick = { desktopBlankMenu = false; showCreateDocDialog = true }
                    )
                    DropdownMenuItem(
                        text = { Text("从访达添加真实文件", color = palette.accentCobalt, fontSize = 12.sp) },
                        onClick = { desktopBlankMenu = false; onOpenFinderToAdd() }
                    )
                }
            }
        }
    }

    if (showCreateFolderDialog) {
        TextInputDialog(
            title = "新建文件夹",
            initial = "",
            placeholder = "输入文件夹名称",
            onDismiss = { showCreateFolderDialog = false },
            onConfirm = { name ->
                showCreateFolderDialog = false
                onCreateFolder(name)
            }
        )
    }

    if (showCreateDocDialog) {
        CreateDocDialog(
            onDismiss = { showCreateDocDialog = false },
            onConfirm = { name, ext ->
                showCreateDocDialog = false
                onCreateDocument(name, ext)
            }
        )
    }

    renamingItem?.let { target ->
        TextInputDialog(
            title = "重命名",
            initial = target.name,
            placeholder = "输入新名称",
            onDismiss = { renamingItem = null },
            onConfirm = { newName ->
                renamingItem = null
                onRenameItem(target, newName)
            }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DesktopGridCell(
    item: DesktopItem,
    orderIndex: Int,      // 在「不含 U 盘」的文件序号；U 盘传 -1
    orderCount: Int,      // 可排序文件总数；U 盘传 0
    onOpen: () -> Unit,
    onOpenExternal: (DesktopItem) -> Unit,
    onRename: (DesktopItem) -> Unit,
    onMove: (Int, Int) -> Unit,
    onRemove: (DesktopItem, Boolean) -> Unit
) {
    val palette = LocalTuyaPalette.current
    var itemMenuOpen by remember(item.id) { mutableStateOf(false) }
    val kind = item.kind
    val orderable = orderIndex >= 0

    Box(contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .combinedClickable(
                    onClick = onOpen,
                    onLongClick = { itemMenuOpen = true }
                )
                .padding(vertical = 6.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(modifier = Modifier.size(54.dp), contentAlignment = Alignment.Center) {
                DesktopItemIcon(item)

                if (item.isShortcut) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .size(16.dp)
                            .clip(CircleShape)
                            .background(palette.accentCobalt)
                            .border(1.2.dp, palette.surfaceCard, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("↗", color = palette.surfaceElevated, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                    }
                }
                if (!item.isDrive && !item.isDirectory) {
                    val extBg = badgeColorFor(kind, item.extension, palette)
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .clip(RoundedCornerShape(4.dp))
                            .background(extBg)
                            .padding(horizontal = 3.dp, vertical = 1.dp)
                    ) {
                        Text(
                            text = FileTypes.badgeOf(kind, item.extension) ?: "",
                            color = palette.paperBg,
                            fontSize = 7.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                if (item.isDrive) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .clip(RoundedCornerShape(4.dp))
                            .background(if (item.driveReadable) palette.accentCobalt else palette.accentCoral)
                            .padding(horizontal = 3.dp, vertical = 1.dp)
                    ) {
                        Text("USB", color = palette.paperBg, fontSize = 7.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            Surface(
                color = palette.surfaceBar.copy(alpha = 0.80f),
                shape = RoundedCornerShape(6.dp)
            ) {
                Text(
                    text = item.name,
                    color = when {
                        !item.exists -> palette.accentCoral
                        item.isDrive && !item.driveReadable -> palette.accentCoral
                        else -> palette.inkPrimary
                    },
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    lineHeight = 12.sp,
                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                )
            }
        }

        DropdownMenu(
            expanded = itemMenuOpen,
            onDismissRequest = { itemMenuOpen = false },
            modifier = Modifier.background(palette.surfaceCard)
        ) {
            DropdownMenuItem(
                text = {
                    Text(
                        if (item.isDrive) {
                            if (item.driveReadable) "在访达中打开 U 盘" else "授权后读取 U 盘"
                        } else {
                            primaryActionLabel(kind)
                        },
                        color = palette.inkPrimary,
                        fontSize = 12.sp,
                        fontWeight = if (kind == FileKind.TEXT || kind == FileKind.PDF ||
                            kind == FileKind.IMAGE || kind == FileKind.APK
                        ) FontWeight.Bold else FontWeight.Normal
                    )
                },
                onClick = {
                    itemMenuOpen = false
                    onOpen()
                }
            )
            if (item.isDrive) {
                if (item.driveDescription.isNotBlank()) {
                    DropdownMenuItem(
                        text = { Text(item.driveDescription, color = palette.inkSecondary, fontSize = 11.sp) },
                        onClick = { itemMenuOpen = false }
                    )
                }
            } else {
                if (!item.isDirectory) {
                    DropdownMenuItem(
                        text = { Text("用其他应用打开", color = palette.inkSecondary, fontSize = 11.sp) },
                        onClick = { itemMenuOpen = false; onOpenExternal(item) }
                    )
                }
                DropdownMenuItem(
                    text = { Text("重命名", color = palette.inkPrimary, fontSize = 12.sp) },
                    onClick = { itemMenuOpen = false; onRename(item) }
                )
                if (orderable && orderIndex > 0) {
                    DropdownMenuItem(
                        text = { Text("前移一格", color = palette.inkSecondary, fontSize = 11.sp) },
                        onClick = { itemMenuOpen = false; onMove(orderIndex, orderIndex - 1) }
                    )
                }
                if (orderable && orderIndex < orderCount - 1) {
                    DropdownMenuItem(
                        text = { Text("后移一格", color = palette.inkSecondary, fontSize = 11.sp) },
                        onClick = { itemMenuOpen = false; onMove(orderIndex, orderIndex + 1) }
                    )
                }
                DropdownMenuItem(
                    text = {
                        Text(
                            if (item.isShortcut) "移除快捷方式" else "删除",
                            color = palette.accentCoral,
                            fontSize = 12.sp
                        )
                    },
                    onClick = {
                        itemMenuOpen = false
                        onRemove(item, !item.isShortcut)
                    }
                )
            }
        }
    }
}

private fun badgeColorFor(kind: FileKind, ext: String, palette: TuyaPalette): Color = when (kind) {
    FileKind.TEXT -> if (ext in setOf("md", "markdown")) palette.accentCobalt else palette.accentMint
    FileKind.PDF -> palette.accentCoral
    FileKind.IMAGE -> palette.accentMustard
    FileKind.APK -> palette.accentCobalt
    else -> palette.inkPrimary.copy(alpha = 0.82f)
}

/** 图标：文件夹 / 各类文件用对应涂鸦图标；图片文件显示真实缩略图（解码失败回退涂鸦图片图标） */
@Composable
private fun DesktopItemIcon(item: DesktopItem) {
    val palette = LocalTuyaPalette.current
    val isImageFile = !item.isDirectory && item.exists && item.kind == FileKind.IMAGE
    var thumbnail by remember(item.path, item.lastModified) { mutableStateOf<ImageBitmap?>(null) }
    if (isImageFile) {
        LaunchedEffect(item.path, item.lastModified) {
            thumbnail = ImageLoader.loadThumbnail(File(item.path), 160)
        }
    }
    val thumb = thumbnail
    if (thumb != null) {
        Image(
            bitmap = thumb,
            contentDescription = item.name,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(50.dp)
                .clip(RoundedCornerShape(8.dp))
                .border(1.2.dp, palette.inkBorder.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
        )
    } else {
        Image(
            painter = painterResource(if (item.isDrive) R.drawable.ic_tuya_usb else tuyaIconFor(item.kind)),
            contentDescription = item.name,
            modifier = Modifier.size(50.dp)
        )
    }
}
