package com.mihomo.gateway.data.store

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class HealthHistoryRecord(
    val time: Long,
    val ok: Boolean,
    val hasGateway: Boolean,
    val detail: String
)

object HealthHistoryCodec {

    fun encode(list: List<HealthHistoryRecord>): String {
        val array = JSONArray()
        list.forEach { item ->
            array.put(
                JSONObject()
                    .put("time", item.time)
                    .put("ok", item.ok)
                    .put("hasGateway", item.hasGateway)
                    .put("detail", item.detail)
            )
        }
        return array.toString()
    }

    fun decode(raw: String): List<HealthHistoryRecord> = runCatching {
        val array = JSONArray(raw)
        (0 until array.length()).mapNotNull { index ->
            val obj = array.optJSONObject(index) ?: return@mapNotNull null
            val time = obj.optLong("time", 0L)
            if (time <= 0L) return@mapNotNull null
            HealthHistoryRecord(
                time = time,
                ok = obj.optBoolean("ok", false),
                hasGateway = obj.optBoolean("hasGateway", true),
                detail = obj.optString("detail")
            )
        }
    }.getOrDefault(emptyList())
}

/** 最近健康检查记录，用于在运行健康弹窗中回溯异常原因。 */
class HealthHistoryStore(context: Context) {

    private val prefs = context.getSharedPreferences("health_history", Context.MODE_PRIVATE)

    @Synchronized
    fun all(): List<HealthHistoryRecord> =
        HealthHistoryCodec.decode(prefs.getString(KEY_RECORDS, "[]").orEmpty())

    @Synchronized
    fun add(record: HealthHistoryRecord) {
        val next = (listOf(record) + all()).take(MAX_RECORDS)
        prefs.edit().putString(KEY_RECORDS, HealthHistoryCodec.encode(next)).apply()
    }

    private companion object {
        const val KEY_RECORDS = "records"
        const val MAX_RECORDS = 30
    }
}
