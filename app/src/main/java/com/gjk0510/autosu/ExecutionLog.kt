package com.gjk0510.autosu

import android.content.Context
import android.util.Log
import java.io.File
import java.io.RandomAccessFile
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * 执行日志：同时写入 Logcat 与应用私有目录内的文件，方便调试。
 *
 * 全局日志用于系统级消息；每个任务各自写入独立文件，便于在卡片与详情页查看。
 * 日志文件不做大小裁剪，完整保留全部历史；界面展示文件大小便于判断占用。
 */
object ExecutionLog {
    private const val TAG = "AutoSU"
    private const val GLOBAL_FILE = "autosu_exec.log"
    private val FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

    fun append(context: Context, message: String) = write(context, GLOBAL_FILE, message)

    fun readLast(context: Context, maxLines: Int = Int.MAX_VALUE): String =
        read(context, GLOBAL_FILE, maxLines)

    fun appendTask(context: Context, taskId: String, message: String) =
        write(context, taskFile(taskId), message)

    fun readLastTask(context: Context, taskId: String, maxLines: Int = Int.MAX_VALUE): String =
        read(context, taskFile(taskId), maxLines)

    fun readAllTask(context: Context, taskId: String): String =
        readAll(context, taskFile(taskId))

    /** 全局日志文件大小（字节）。 */
    fun sizeOf(context: Context): Long = fileSize(context, GLOBAL_FILE)

    /** 单个任务日志文件大小（字节）。 */
    fun sizeOfTask(context: Context, taskId: String): Long = fileSize(context, taskFile(taskId))

    /** 把字节数格式化成便于阅读的大小，如 "512 B"、"12.3 KB"、"1.05 MB"。 */
    fun formatSize(bytes: Long): String = when {
        bytes <= 0L -> "0 B"
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
        else -> String.format(Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0))
    }

    fun clear(context: Context) {
        File(context.filesDir, GLOBAL_FILE).delete()
    }

    fun clearTask(context: Context, taskId: String) {
        File(context.filesDir, taskFile(taskId)).delete()
    }

    private fun taskFile(taskId: String): String = "task_${taskId}.log"

    private fun fileSize(context: Context, fileName: String): Long =
        File(context.filesDir, fileName).let { if (it.exists()) it.length() else 0L }

    private fun write(context: Context, fileName: String, message: String) {
        val line = "${FORMATTER.format(LocalDateTime.now())} $message"
        Log.i(TAG, line)

        val file = File(context.filesDir, fileName)
        try {
            synchronized(this) {
                // 不裁剪：超过任何阈值都继续追加，保证历史完整。
                file.appendText(line + "\n")
            }
        } catch (e: Exception) {
            Log.w(TAG, "写入日志文件失败: ${e.message}")
        }
    }

    private fun read(context: Context, fileName: String, maxLines: Int): String {
        val file = File(context.filesDir, fileName)
        if (!file.exists()) return "暂无执行日志"
        if (maxLines <= 0) return "暂无执行日志"
        return try {
            val lines = if (maxLines == Int.MAX_VALUE) file.readLines()
            else readTailLines(file, maxLines)
            if (lines.isEmpty()) "暂无执行日志" else lines.joinToString("\n")
        } catch (e: Exception) {
            "读取日志失败: ${e.message}"
        }
    }

    /**
     * 只读取文件末尾一段来取最后 [maxLines] 行，避免在小预览场景读整个日志文件。
     * 先按每行 256 字节估算读取量，行数不够（说明有超长行）再翻倍读取，
     * 直到凑够行数或读到文件头，避免超长输出行把预览挤成空白。
     */
    private fun readTailLines(file: File, maxLines: Int): List<String> {
        val length = file.length()
        if (length <= 0L) return emptyList()
        var readBytes = (maxLines.toLong() * 256L + 32L).coerceAtMost(length)
        while (true) {
            val buffer = ByteArray(readBytes.toInt())
            RandomAccessFile(file, "r").use { raf ->
                raf.seek(length - readBytes)
                raf.readFully(buffer)
            }
            val chunks = String(buffer, Charsets.UTF_8).split("\n").toMutableList()
            // 文件以换行结尾时 split 会留下末尾空串，去掉它，否则预览行会是空白。
            while (chunks.isNotEmpty() && chunks.last().isEmpty()) chunks.removeAt(chunks.size - 1)
            // 若不是从文件头开始读，首块是从行中间截断的半行，需丢弃。
            val meaningful = if (readBytes < length) chunks.drop(1) else chunks
            val lines = meaningful.takeLast(maxLines)
            if (lines.size >= maxLines || readBytes >= length) return lines
            readBytes = (readBytes * 2).coerceAtMost(length)
        }
    }

    private fun readAll(context: Context, fileName: String): String {
        val file = File(context.filesDir, fileName)
        if (!file.exists()) return "暂无执行日志"
        return try {
            val text = file.readText()
            if (text.isBlank()) "暂无执行日志" else text
        } catch (e: Exception) {
            "读取日志失败: ${e.message}"
        }
    }
}
