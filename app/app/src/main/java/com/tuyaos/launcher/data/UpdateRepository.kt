package com.tuyaos.launcher.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** 服务器上 version.json 的内容 */
data class UpdateInfo(
    val channel: String,
    val versionCode: Int,
    val versionName: String,
    val apkUrl: String,
    val sha256: String,
    val sizeBytes: Long,
    val changelog: String,
    val publishedAt: String
)

/** 「检查更新」界面状态 */
sealed interface UpdateUiState {
    data object Idle : UpdateUiState
    data object Checking : UpdateUiState
    data object UpToDate : UpdateUiState
    data class Available(val info: UpdateInfo) : UpdateUiState
    data class Downloading(val percent: Int) : UpdateUiState
    data class Ready(val file: File, val info: UpdateInfo) : UpdateUiState
    data class Failed(val message: String) : UpdateUiState
}

/**
 * 检查更新与下载安装包。
 *
 * 服务器就是一个静态 JSON（腾讯云 COS），字段见 [UpdateInfo]。
 * 更新包下载到应用缓存目录，校验 SHA-256 后再交给系统安装器；
 * 因为同包名同签名，覆盖安装会保留设置、桌面文件、备忘录与权限。
 */
class UpdateRepository(
    private val context: Context,
    private val manifestUrl: String
) {

    /** 返回新版本信息；已是最新返回 null */
    suspend fun check(): Result<UpdateInfo?> = withContext(Dispatchers.IO) {
        runCatching {
            val text = httpGetText(manifestUrl)
            val json = JSONObject(text)
            val info = UpdateInfo(
                channel = json.optString("channel"),
                versionCode = json.optInt("versionCode", 0),
                versionName = json.optString("versionName"),
                apkUrl = json.optString("apkUrl"),
                sha256 = json.optString("sha256").lowercase(),
                sizeBytes = json.optLong("sizeBytes", 0L),
                changelog = json.optString("changelog"),
                publishedAt = json.optString("publishedAt")
            )
            if (info.versionCode <= currentVersionCode() || info.apkUrl.isBlank()) null else info
        }
    }

    fun currentVersionCode(): Int = context.packageManager
        .getPackageInfo(context.packageName, 0).let {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                it.longVersionCode.toInt()
            } else {
                @Suppress("DEPRECATION")
                it.versionCode
            }
        }

    /** 下载安装包并校验 SHA-256；返回下载好的文件 */
    suspend fun download(info: UpdateInfo, onProgress: (Int) -> Unit): Result<File> =
        withContext(Dispatchers.IO) {
            runCatching {
                val dir = File(context.cacheDir, "updates").apply { if (!exists()) mkdirs() }
                // 先清掉上一次下载的包，避免缓存里越堆越多（安装完成后也会被系统回收）
                dir.listFiles()?.forEach { it.delete() }
                // 每次用新文件名，避免旧包混进来
                val target = File(dir, "update-${info.versionCode}-${System.currentTimeMillis()}.apk")
                val conn = (URL(info.apkUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 15_000
                    readTimeout = 30_000
                    instanceFollowRedirects = true
                    setRequestProperty("Accept", "application/octet-stream")
                }
                try {
                    val code = conn.responseCode
                    if (code !in 200..299) error("下载失败：HTTP $code")
                    val total = conn.contentLengthLong.takeIf { it > 0 } ?: info.sizeBytes
                    conn.inputStream.use { input ->
                        target.outputStream().use { output ->
                            val buf = ByteArray(64 * 1024)
                            var done = 0L
                            var lastPercent = -1
                            while (true) {
                                val n = input.read(buf)
                                if (n <= 0) break
                                output.write(buf, 0, n)
                                done += n
                                if (total > 0) {
                                    val p = (done * 100 / total).toInt().coerceIn(0, 100)
                                    if (p != lastPercent) {
                                        lastPercent = p
                                        onProgress(p)
                                    }
                                }
                            }
                        }
                    }
                } finally {
                    conn.disconnect()
                }

                if (info.sizeBytes > 0 && target.length() != info.sizeBytes) {
                    target.delete()
                    error("下载不完整（${target.length()} / ${info.sizeBytes} 字节）")
                }
                if (info.sha256.isNotBlank()) {
                    val actual = sha256Of(target)
                    if (!actual.equals(info.sha256, ignoreCase = true)) {
                        target.delete()
                        error("安装包校验失败，已丢弃，请重试")
                    }
                }
                onProgress(100)
                target
            }
        }

    private fun httpGetText(url: String): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 15_000
            instanceFollowRedirects = true
            // 版本信息必须拿最新的，不走任何缓存
            useCaches = false
            setRequestProperty("Cache-Control", "no-cache")
            setRequestProperty("Pragma", "no-cache")
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) error("服务器返回 HTTP $code")
            return conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun sha256Of(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        /** 各渠道的 version.json 地址：上传到 COS 后把这里换成实际地址 */
        const val URL_P26 = "https://tuyaos-update-1443675672.cos.ap-guangzhou.myqcloud.com/apps/tuyaos-p26/version.json"
        const val URL_Q25 = "https://tuyaos-update-1443675672.cos.ap-guangzhou.myqcloud.com/apps/tuyaos-q25/version.json"
    }
}
