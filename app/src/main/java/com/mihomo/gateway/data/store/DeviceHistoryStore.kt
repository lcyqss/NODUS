package com.mihomo.gateway.data.store

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class PersistedDevice(
    val ip: String,
    val mac: String,
    val label: String,
    val lastSeen: Long,
    val traffic: Long
)

/** 连接页设备历史与用户自定义设备别名持久化。 */
class DeviceHistoryStore(context: Context) {

    private val prefs = context.getSharedPreferences("device_history", Context.MODE_PRIVATE)

    fun loadDevices(): List<PersistedDevice> = runCatching {
        val array = JSONArray(prefs.getString(KEY_DEVICES, "[]").orEmpty())
        (0 until array.length()).mapNotNull { index ->
            val obj = array.optJSONObject(index) ?: return@mapNotNull null
            val ip = obj.optString("ip")
            if (ip.isBlank()) return@mapNotNull null
            PersistedDevice(
                ip = ip,
                mac = obj.optString("mac"),
                label = obj.optString("label"),
                lastSeen = obj.optLong("lastSeen", 0L),
                traffic = obj.optLong("traffic", 0L)
            )
        }
    }.getOrDefault(emptyList())

    fun saveDevices(devices: List<PersistedDevice>) {
        val array = JSONArray()
        devices.forEach { d ->
            array.put(
                JSONObject()
                    .put("ip", d.ip)
                    .put("mac", d.mac)
                    .put("label", d.label)
                    .put("lastSeen", d.lastSeen)
                    .put("traffic", d.traffic)
            )
        }
        prefs.edit().putString(KEY_DEVICES, array.toString()).apply()
    }

    fun loadAliases(): Map<String, String> = runCatching {
        val obj = JSONObject(prefs.getString(KEY_ALIASES, "{}").orEmpty())
        obj.keys().asSequence().associateWith { obj.optString(it) }
    }.getOrDefault(emptyMap())

    fun saveAliases(aliases: Map<String, String>) {
        val obj = JSONObject()
        aliases.forEach { (key, value) -> obj.put(key, value) }
        prefs.edit().putString(KEY_ALIASES, obj.toString()).apply()
    }

    private companion object {
        const val KEY_DEVICES = "devices"
        const val KEY_ALIASES = "aliases"
    }
}
