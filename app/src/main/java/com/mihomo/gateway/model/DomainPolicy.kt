package com.mihomo.gateway.model

import org.json.JSONArray
import org.json.JSONObject

/** 域名策略支持的匹配方式。 */
enum class DomainMatchKind(val wire: String, val label: String) {
    DOMAIN("DOMAIN", "精确域名"),
    SUFFIX("DOMAIN-SUFFIX", "域名后缀"),
    KEYWORD("DOMAIN-KEYWORD", "域名关键字");

    companion object {
        fun fromWire(value: String): DomainMatchKind? =
            entries.firstOrNull { it.wire.equals(value, ignoreCase = true) }
    }
}

data class DomainPattern(
    val kind: DomainMatchKind = DomainMatchKind.SUFFIX,
    val value: String = ""
) {
    fun toRule(target: String): String? {
        val v = value.trim().trimStart('.')
        if (v.isBlank()) return null
        if (v.contains(',') || v.any { it.isWhitespace() }) return null
        return "${kind.wire},$v,$target"
    }
}

enum class DomainTargetMode {
    /** 直接选择现有策略组 / 节点 / DIRECT / REJECT。 */
    EXISTING,
    /** 与设备策略一致：按标签条件选择，并支持回落条件。 */
    SELECTOR
}

/**
 * 普通设备（未绑定设备策略）使用的域名策略。
 * 通过 mihomo SUB-RULE 隔离，设备策略的 devrule 不会包含这些规则。
 */
data class DomainPolicy(
    val id: String,
    val name: String = "",
    val enabled: Boolean = true,
    val order: Int = 0,
    val patterns: List<DomainPattern> = emptyList(),
    val mode: DomainTargetMode = DomainTargetMode.EXISTING,
    val existingTarget: String = "DIRECT",
    val primary: DeviceSelector = DeviceSelector(),
    val fallback: DeviceSelector = DeviceSelector(),
    val maxDelayMs: Int = 0,
    val scheduleIntervalSec: Int = 0
) {
    /** 生成的内部组名；existed 模式下不使用。 */
    val groupName: String
        get() = "__dom_" + id.replace("-", "").take(8)

    val displayName: String
        get() = name.ifBlank { patterns.firstOrNull()?.value ?: id.take(8) }
}

/** 判断连接主机名是否命中该域名策略的任一条 pattern；仅启用的策略参与。 */
fun DomainPolicy.matchesHost(host: String): Boolean = matchingPattern(host) != null

/** 返回首个命中的 pattern（按配置顺序）；未启用或未命中时返回 null。 */
fun DomainPolicy.matchingPattern(host: String): DomainPattern? {
    if (!enabled) return null
    val normalized = host.trim().lowercase().trimEnd('.')
    if (normalized.isEmpty()) return null
    return patterns.firstOrNull { pattern ->
        val value = pattern.value.trim().trimStart('.').lowercase()
        if (value.isEmpty()) return@firstOrNull false
        when (pattern.kind) {
            DomainMatchKind.DOMAIN -> normalized == value
            DomainMatchKind.SUFFIX -> normalized == value || normalized.endsWith(".$value")
            DomainMatchKind.KEYWORD -> normalized.contains(value)
        }
    }
}

object DomainPolicyCodec {

    fun decode(raw: String): List<DomainPolicy> {
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { index ->
                val obj = array.optJSONObject(index) ?: return@mapNotNull null
                val id = obj.optString("id")
                if (id.isBlank()) return@mapNotNull null
                DomainPolicy(
                    id = id,
                    name = obj.optString("name"),
                    enabled = obj.optBoolean("enabled", true),
                    order = obj.optInt("order", index),
                    patterns = decodePatterns(obj.optJSONArray("patterns")),
                    mode = runCatching {
                        DomainTargetMode.valueOf(obj.optString("mode", "EXISTING"))
                    }.getOrDefault(DomainTargetMode.EXISTING),
                    existingTarget = obj.optString("existingTarget", "DIRECT"),
                    primary = decodeSelector(obj.optJSONObject("primary")),
                    fallback = decodeSelector(obj.optJSONObject("fallback")),
                    maxDelayMs = obj.optInt("maxDelayMs", 0),
                    scheduleIntervalSec = obj.optInt("scheduleIntervalSec", 0)
                )
            }
        }.getOrDefault(emptyList())
    }

    fun encode(list: List<DomainPolicy>): String {
        val array = JSONArray()
        list.forEach { item ->
            array.put(
                JSONObject()
                    .put("id", item.id)
                    .put("name", item.name)
                    .put("enabled", item.enabled)
                    .put("order", item.order)
                    .put("mode", item.mode.name)
                    .put("existingTarget", item.existingTarget)
                    .put("patterns", encodePatterns(item.patterns))
                    .put("primary", encodeSelector(item.primary))
                    .put("fallback", encodeSelector(item.fallback))
                    .put("maxDelayMs", item.maxDelayMs)
                    .put("scheduleIntervalSec", item.scheduleIntervalSec)
            )
        }
        return array.toString()
    }

    private fun decodePatterns(array: JSONArray?): List<DomainPattern> {
        if (array == null) return emptyList()
        return (0 until array.length()).mapNotNull { index ->
            val obj = array.optJSONObject(index) ?: return@mapNotNull null
            val kind = DomainMatchKind.fromWire(obj.optString("kind")) ?: return@mapNotNull null
            val value = obj.optString("value")
            if (value.isBlank()) null else DomainPattern(kind, value)
        }
    }

    private fun encodePatterns(patterns: List<DomainPattern>): JSONArray {
        val array = JSONArray()
        patterns.forEach {
            array.put(JSONObject().put("kind", it.kind.wire).put("value", it.value))
        }
        return array
    }

    private fun decodeSelector(obj: JSONObject?): DeviceSelector {
        val exprObj = obj?.optJSONObject("expr") ?: return DeviceSelector()
        return DeviceSelector(DevicePolicyCodec.decodeExpr(exprObj))
    }

    private fun encodeSelector(selector: DeviceSelector): JSONObject {
        val obj = JSONObject()
        selector.expr?.let { obj.put("expr", DevicePolicyCodec.encodeExpr(it)) }
        return obj
    }
}
