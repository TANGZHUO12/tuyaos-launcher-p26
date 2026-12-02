package com.tuyaos.launcher.data

import java.io.File

/** 桌面 / 访达里一个条目的类型，决定点开时走哪个内置窗口 */
enum class FileKind { FOLDER, TEXT, PDF, IMAGE, APK, OTHER }

object FileTypes {
    private val TEXT_EXT = setOf("txt", "md", "markdown")
    private val IMAGE_EXT = setOf("jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "heif", "avif", "wbmp")

    /** 内置文本编辑器能处理的最大文件（2MB） */
    private const val MAX_EDITABLE_TEXT_BYTES = 2_000_000L

    fun kindOf(file: File): FileKind {
        if (file.isDirectory) return FileKind.FOLDER
        return kindOfExtension(file.extension.lowercase())
    }

    fun kindOfExtension(ext: String): FileKind = when {
        ext in TEXT_EXT -> FileKind.TEXT
        ext == "pdf" -> FileKind.PDF
        ext in IMAGE_EXT -> FileKind.IMAGE
        ext == "apk" -> FileKind.APK
        else -> FileKind.OTHER
    }

    fun isEditableTextFile(file: File): Boolean =
        !file.isDirectory && file.extension.lowercase() in TEXT_EXT && file.length() <= MAX_EDITABLE_TEXT_BYTES

    /** 桌面图标上的小角标文字 */
    fun badgeOf(kind: FileKind, ext: String): String? = when (kind) {
        FileKind.FOLDER -> null
        FileKind.PDF -> "PDF"
        FileKind.IMAGE -> "IMG"
        FileKind.APK -> "APK"
        FileKind.TEXT -> ext.take(4).uppercase()
        FileKind.OTHER -> ext.take(4).uppercase().ifEmpty { null }
    }
}
