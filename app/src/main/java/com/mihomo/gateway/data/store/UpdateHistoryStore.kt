package com.mihomo.gateway.data.store

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class UpdateHistoryRecord(
    val time: Long,
    val category: String,
    val success: Boolean,
    val title: String,
    val detail: String = ""
)

object UpdateHistoryCodec {

    fun encode(list: List<UpdateHistoryRecord>): String {
        val array = JSONArray()
        list.forEach { item ->
            array.put(
                JSONObject()
                    .put("time", item.time)
                    .put("category", item.category)
                    .put("success", item.success)
                    .put("title", item.title)
                    .put("detail", item.detail)
            )
        }
        return array.toString()
    }

    fun decode(raw: String): List<UpdateHistoryRecord> = runCatching {
        val array = JSONArray(raw)
        (0 until array.length()).mapNotNull { index ->
            val obj = array.optJSONObject(index) ?: return@mapNotNull null
            val category = obj.optString("category")
            val title = obj.optString("title")
            if (category.isBlank() && title.isBlank()) return@mapNotNull null
            UpdateHistoryRecord(
                time = obj.optLong("time", 0L),
                category = category,
                success = obj.optBoolean("success", false),
                title = title,
                detail = obj.optString("detail")
            )
        }
    }.getOrDefault(emptyList())
}

/** 记录 Geo / 内核 / 应用更新检查与安装结果，保留最近若干条用于回溯。 */
class UpdateHistoryStore(context: Context) {

    private val prefs = context.getSharedPreferences("update_history", Context.MODE_PRIVATE)

    @Synchronized
    fun all(): List<UpdateHistoryRecord> =
        UpdateHistoryCodec.decode(prefs.getString(KEY_RECORDS, "[]").orEmpty())

    @Synchronized
    fun list(category: String, limit: Int = 30): List<UpdateHistoryRecord> =
        all().filter { it.category == category }.take(limit)

    @Synchronized
    fun add(record: UpdateHistoryRecord) {
        val next = (listOf(record) + all()).take(MAX_RECORDS)
        prefs.edit().putString(KEY_RECORDS, UpdateHistoryCodec.encode(next)).apply()
    }

    private companion object {
        const val KEY_RECORDS = "records"
        const val MAX_RECORDS = 60
    }
}
