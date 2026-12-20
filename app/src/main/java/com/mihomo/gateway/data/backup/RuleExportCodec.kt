package com.mihomo.gateway.data.backup

import com.mihomo.gateway.model.CustomRule
import com.mihomo.gateway.model.RuleKind
import org.json.JSONArray
import org.json.JSONObject

data class RuleExportItem(
    val kind: RuleKind,
    val value: String,
    val target: String,
    val enabled: Boolean,
    val noResolve: Boolean
)

data class RuleExportResult(
    val items: List<RuleExportItem>,
    val skipped: Int
)

/** 自定义规则独立导入/导出格式，兼容整包备份里的 rules 字段。 */
object RuleExportCodec {

    const val VERSION = 1

    fun encode(rules: List<CustomRule>): String {
        val array = JSONArray()
        rules.forEach { rule ->
            array.put(
                JSONObject()
                    .put("kind", rule.kind.wire)
                    .put("value", rule.value)
                    .put("target", rule.target)
                    .put("enabled", rule.enabled)
                    .put("noResolve", rule.noResolve)
            )
        }
        return JSONObject()
            .put("version", VERSION)
            .put("app", "mihomo-gateway")
            .put("rules", array)
            .toString(2)
    }

    fun decode(raw: String): Result<RuleExportResult> {
        val root = runCatching { JSONObject(raw) }.getOrElse {
            return Result.failure(IllegalArgumentException("规则内容不是合法 JSON"))
        }
        val array = root.optJSONArray("rules")
            ?: return Result.failure(IllegalArgumentException("缺少 rules 数组"))
        var skipped = 0
        val items = buildList {
            for (index in 0 until array.length()) {
                val obj = array.optJSONObject(index)
                if (obj == null) {
                    skipped++
                    continue
                }
                val kind = RuleKind.fromWire(obj.optString("kind"))
                val value = obj.optString("value").trim()
                val target = obj.optString("target").trim()
                if (kind == null || value.isBlank() || target.isBlank()) {
                    skipped++
                    continue
                }
                add(
                    RuleExportItem(
                        kind = kind,
                        value = value,
                        target = target,
                        enabled = obj.optBoolean("enabled", true),
                        noResolve = obj.optBoolean("noResolve", kind.needsNoResolve)
                    )
                )
            }
        }
        if (items.isEmpty() && skipped == 0) {
            return Result.failure(IllegalArgumentException("没有可导入的规则"))
        }
        return Result.success(RuleExportResult(items, skipped))
    }
}
