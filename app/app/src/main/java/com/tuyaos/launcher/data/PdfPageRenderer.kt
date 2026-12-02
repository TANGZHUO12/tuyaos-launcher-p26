package com.tuyaos.launcher.data

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.LruCache
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/**
 * 只读 PDF 渲染器（基于系统 PdfRenderer，零第三方依赖）：
 * - PdfRenderer 不是线程安全的，且同一时刻只能打开一页，所以所有调用都排到一条专用线程上
 * - 页面按「当前需要的像素宽度」渲染成位图，LRU 缓存（按字节计），滚动回去的页不重复渲染
 * - 打开时预读每页宽高比，列表先用占位排版，页图到了再补上
 */
class PdfPageRenderer(private val file: File) {

    class OpenException(message: String, cause: Throwable? = null) : Exception(message, cause)

    data class DocInfo(val pageCount: Int, val aspects: List<Float>)

    @Volatile
    private var doc: DocInfo? = null

    @Volatile
    private var closed = false

    private val thread: ExecutorService =
        Executors.newSingleThreadExecutor { r -> Thread(r, "TuyaPdfRenderer").apply { isDaemon = true } }
    private val dispatcher: CoroutineDispatcher = thread.asCoroutineDispatcher()

    private var renderer: PdfRenderer? = null
    private var pfd: ParcelFileDescriptor? = null

    // 被逐出的位图可能仍被某一帧持有，这里不手动 recycle（会触发 "use a recycled bitmap" 崩溃），交给 GC
    private val cache = object : LruCache<String, Bitmap>(MAX_CACHE_BYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    val pageCount: Int get() = doc?.pageCount ?: 0

    fun aspectOf(index: Int): Float = doc?.aspects?.getOrNull(index) ?: DEFAULT_ASPECT

    suspend fun open(): DocInfo = onThread {
        closeLocked()
        val fd = try {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        } catch (e: Exception) {
            throw OpenException("无法打开文件：${e.message}", e)
        }
        try {
            val r = PdfRenderer(fd)
            renderer = r
            pfd = fd
            val count = r.pageCount
            val aspects = ArrayList<Float>(count)
            for (i in 0 until count) {
                aspects += if (i < PRESCAN_LIMIT) {
                    val page = r.openPage(i)
                    try {
                        page.width.toFloat() / page.height.toFloat().coerceAtLeast(1f)
                    } finally {
                        page.close()
                    }
                } else {
                    DEFAULT_ASPECT
                }
            }
            DocInfo(count, aspects).also { doc = it }
        } catch (e: SecurityException) {
            closeLocked()
            throw OpenException("这份 PDF 设了打开密码，无法直接浏览", e)
        } catch (e: Exception) {
            closeLocked()
            throw OpenException("无法解析这份 PDF：${e.message ?: "文件可能已损坏"}", e)
        }
    } ?: throw OpenException("渲染器已关闭")

    /** 渲染第 [index] 页（0 起），宽度为 [widthPx]；超宽会被钳制，避免单页吃掉过多内存 */
    suspend fun renderPage(index: Int, widthPx: Int): Bitmap? {
        val info = doc ?: return null
        if (index !in 0 until info.pageCount) return null
        val width = widthPx.coerceIn(MIN_RENDER_WIDTH, MAX_RENDER_WIDTH)
        val key = "$index@$width"
        cache.get(key)?.let { return it }
        return onThread {
            val r = renderer ?: return@onThread null
            cache.get(key)?.let { return@onThread it }
            val page = runCatching { r.openPage(index) }.getOrNull() ?: return@onThread null
            try {
                val height = (width / info.aspects[index]).roundToInt().coerceIn(1, MAX_RENDER_HEIGHT)
                val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                bmp.eraseColor(Color.WHITE)
                // 目标位图已按页面宽高比建好，整页正好铺满
                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                cache.put(key, bmp)
                bmp
            } catch (e: Throwable) {
                null
            } finally {
                page.close()
            }
        }
    }

    /** 关闭并释放；之后任何 open / render 都返回 null，可安全重复调用 */
    fun close() {
        if (closed) return
        closed = true
        runCatching { thread.execute { closeLocked() } }
        thread.shutdown()
        cache.evictAll()
        doc = null
    }

    private fun closeLocked() {
        runCatching { renderer?.close() }
        runCatching { pfd?.close() }
        renderer = null
        pfd = null
    }

    private suspend fun <T> onThread(block: () -> T): T? = withContext(dispatcher) {
        if (closed) null else block()
    }

    companion object {
        private const val MIN_RENDER_WIDTH = 240
        const val MAX_RENDER_WIDTH = 2200
        private const val MAX_RENDER_HEIGHT = 3200
        private const val PRESCAN_LIMIT = 800
        private const val DEFAULT_ASPECT = 0.7071f
        private const val MAX_CACHE_BYTES = 128 * 1024 * 1024
    }
}
