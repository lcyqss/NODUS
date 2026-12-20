package com.mihomo.gateway.data.store

import android.content.Context
import com.mihomo.gateway.model.LogEntry
import org.json.JSONObject
import java.io.File
import java.util.Locale

/** 客户端日志持久化：JSON Lines，限制行数与文件大小，供重启后查看与诊断包导出。 */
class LogStore(context: Context) {

    private val file = File(context.filesDir, "logs/client.log")
    private val lock = Any()

    fun readTail(maxLines: Int = 500): List<LogEntry> = synchronized(lock) {
        if (!file.exists()) return emptyList()
        runCatching {
            file.useLines { lines ->
                lines.mapNotNull { decodeLine(it) }.toList().takeLast(maxLines)
            }
        }.getOrDefault(emptyList())
    }

    fun append(entry: LogEntry) = synchronized(lock) {
        runCatching {
            file.parentFile?.mkdirs()
            if (file.exists() && file.length() > MAX_BYTES) {
                val lines = file.useLines { it.toList().takeLast(MAX_LINES) }
                file.writeText(lines.joinToString("\n") + if (lines.isEmpty()) "" else "\n")
            }
            file.appendText(encodeLine(entry) + "\n")
        }
    }

    fun clear() = synchronized(lock) {
        runCatching { if (file.exists()) file.writeText("") }
    }

    fun tailText(maxLines: Int = 200): String {
        val entries = readTail(maxLines)
        if (entries.isEmpty()) return ""
        val format = java.text.SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault())
        return entries.joinToString("\n") { entry ->
            "${format.format(java.util.Date(entry.time))} ${entry.level.uppercase()} ${entry.payload}"
        }
    }

    companion object {
        private const val MAX_LINES = 5000
        private const val MAX_BYTES = 2 * 1024 * 1024

        fun encodeLine(entry: LogEntry): String = JSONObject()
            .put("time", entry.time)
            .put("level", entry.level)
            .put("payload", entry.payload)
            .toString()

        fun decodeLine(line: String): LogEntry? = runCatching {
            val obj = JSONObject(line)
            val payload = obj.optString("payload")
            if (payload.isBlank()) {
                null
            } else {
                LogEntry(
                    level = obj.optString("level", "info").ifBlank { "info" },
                    payload = payload,
                    time = obj.optLong("time", 0L)
                )
            }
        }.getOrNull()
    }
}
