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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tuyaos.launcher.R
import com.tuyaos.launcher.data.DesktopItem
import com.tuyaos.launcher.ui.theme.LocalTuyaPalette

/**
 * 中间涂鸦OS文件桌面：
 * - 严格 4 列规范网格自动整理对齐，绝不散乱偏移
 * - 仅放文件夹和文件快捷方式（不放应用图标）
 * - 极简留白：无多余中央提示文字，底部仅保留「+ 新建文件夹」与「从访达添加文件」
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DesktopCanvas(
    items: List<DesktopItem>,
    onOpenFolder: (String) -> Unit,
    onOpenFile: (DesktopItem) -> Unit,
    onCreateFolder: (String) -> Unit,
    onOpenFinderToPin: () -> Unit,
    onRenameItem: (DesktopItem, String) -> Unit,
    onRemoveItem: (DesktopItem, Boolean) -> Unit,
    onMoveItem: (Int, Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalTuyaPalette.current
    var showCreateFolderDialog by remember { mutableStateOf(false) }
    var renamingItem by remember { mutableStateOf<DesktopItem?>(null) }
    var desktopBlankMenu by remember { mutableStateOf(false) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .combinedClickable(
                interactionSource = null,
                indication = null,
                onClick = {},
                onLongClick = { desktopBlankMenu = true }
            )
            .padding(horizontal = 8.dp, vertical = 10.dp)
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
                itemsIndexed(items, key = { _, it -> it.id }) { index, item ->
                    var itemMenuOpen by remember(item.id) { mutableStateOf(false) }
                    Box(contentAlignment = Alignment.TopCenter) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .combinedClickable(
                                    onClick = {
                                        if (item.isDirectory) onOpenFolder(item.path)
                                        else onOpenFile(item)
                                    },
                                    onLongClick = { itemMenuOpen = true }
                                )
                                .padding(vertical = 6.dp, horizontal = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Box(modifier = Modifier.size(54.dp), contentAlignment = Alignment.Center) {
                                Image(
                                    painter = painterResource(
                                        if (item.isDirectory) R.drawable.ic_tuya_folder else R.drawable.ic_tuya_file
                                    ),
                                    contentDescription = item.name,
                                    modifier = Modifier.size(50.dp)
                                )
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
                                if (!item.isDirectory && item.extension.isNotEmpty()) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.BottomEnd)
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(palette.inkPrimary.copy(alpha = 0.82f))
                                            .padding(horizontal = 3.dp, vertical = 1.dp)
                                    ) {
                                        Text(
                                            text = item.extension.take(4).uppercase(),
                                            color = palette.paperBg,
                                            fontSize = 7.sp,
                                            fontWeight = FontWeight.Bold
                                        )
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
                                    color = if (item.exists) palette.inkPrimary else palette.accentCoral,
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
                                text = { Text(if (item.isDirectory) "在访达中打开" else "打开文件", color = palette.inkPrimary, fontSize = 12.sp) },
                                onClick = {
                                    itemMenuOpen = false
                                    if (item.isDirectory) onOpenFolder(item.path) else onOpenFile(item)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("重命名", color = palette.inkPrimary, fontSize = 12.sp) },
                                onClick = { itemMenuOpen = false; renamingItem = item }
                            )
                            if (index > 0) {
                                DropdownMenuItem(
                                    text = { Text("前移一格", color = palette.inkSecondary, fontSize = 11.sp) },
                                    onClick = { itemMenuOpen = false; onMoveItem(index, index - 1) }
                                )
                            }
                            if (index < items.lastIndex) {
                                DropdownMenuItem(
                                    text = { Text("后移一格", color = palette.inkSecondary, fontSize = 11.sp) },
                                    onClick = { itemMenuOpen = false; onMoveItem(index, index + 1) }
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
                                    onRemoveItem(item, !item.isShortcut)
                                }
                            )
                        }
                    }
                }
            }
        }

        // 底部仅保留最核心的两个清爽按钮
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SmallGraffitiChip("+ 新建文件夹", palette.accentMustard) { showCreateFolderDialog = true }
            SmallGraffitiChip("从访达添加文件", palette.accentCobalt) { onOpenFinderToPin() }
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
                    text = { Text("从访达添加文件", color = palette.accentCobalt, fontSize = 12.sp) },
                    onClick = { desktopBlankMenu = false; onOpenFinderToPin() }
                )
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

@Composable
fun SmallGraffitiChip(
    text: String,
    accent: androidx.compose.ui.graphics.Color,
    onClick: () -> Unit
) {
    val palette = LocalTuyaPalette.current
    Surface(
        color = palette.surfaceBar,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.2.dp, palette.inkBorder.copy(alpha = 0.65f)),
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(accent)
            )
            Spacer(Modifier.width(5.dp))
            Text(
                text = text,
                color = palette.inkPrimary,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
fun TextInputDialog(
    title: String,
    initial: String,
    placeholder: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    val palette = LocalTuyaPalette.current
    var text by remember(initial) { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surfaceCard,
        title = { Text(title, color = palette.inkPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                placeholder = { Text(placeholder, fontSize = 12.sp) }
            )
        },
        confirmButton = {
            TextButton(onClick = { if (text.isNotBlank()) onConfirm(text.trim()) }) {
                Text("确定", color = palette.accentCobalt, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = palette.inkSecondary)
            }
        }
    )
}
