package com.mihomo.gateway.data.store

import android.content.Context
import com.mihomo.gateway.model.CustomRule
import com.mihomo.gateway.model.RuleKind
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * 自定义规则持久化：独立 JSON 文件，不写入订阅原文。
 */
class RuleStore(context: Context) {

    private val file = File(context.filesDir, "custom_rules.json")
    private val _rules = MutableStateFlow(load())
    val rules: StateFlow<List<CustomRule>> = _rules.asStateFlow()

    fun snapshot(): List<CustomRule> = _rules.value

    fun add(rule: CustomRule): Result<List<CustomRule>> = save(_rules.value + rule)

    fun update(rule: CustomRule): Result<List<CustomRule>> =
        save(_rules.value.map { if (it.id == rule.id) rule else it })

    fun delete(id: String): Result<List<CustomRule>> =
        save(_rules.value.filterNot { it.id == id })

    fun replace(list: List<CustomRule>): Result<List<CustomRule>> = save(list)

    fun move(id: String, up: Boolean): Result<List<CustomRule>> {
        val list = _rules.value.toMutableList()
        val index = list.indexOfFirst { it.id == id }
        if (index < 0) return Result.success(list)
        val target = if (up) index - 1 else index + 1
        if (target !in list.indices) return Result.success(list)
        val item = list.removeAt(index)
        list.add(target, item)
        return save(list)
    }

    fun newRule(
        kind: RuleKind,
        value: String,
        target: String,
        noResolve: Boolean
    ): CustomRule = CustomRule(
        id = UUID.randomUUID().toString(),
        kind = kind,
        value = value,
        target = target,
        enabled = true,
        noResolve = noResolve
    )

    private fun save(list: List<CustomRule>): Result<List<CustomRule>> {
        val array = JSONArray()
        list.forEach { rule ->
            array.put(
                JSONObject()
                    .put("id", rule.id)
                    .put("kind", rule.kind.wire)
                    .put("value", rule.value)
                    .put("target", rule.target)
                    .put("enabled", rule.enabled)
                    .put("noResolve", rule.noResolve)
                    .put("createdAt", rule.createdAt)
            )
        }
        return runCatching {
            // 先写临时文件再原子替换，避免写盘中途失败损坏规则文件
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(array.toString())
            if (file.exists()) file.delete()
            if (!tmp.renameTo(file)) {
                tmp.copyTo(file, overwrite = true)
                tmp.delete()
            }
            _rules.value = list
            list
        }.onFailure { error ->
            android.util.Log.e("GW-Rule", "save failed: ${error.message}")
        }
    }

    private fun load(): List<CustomRule> {
        if (!file.exists()) return emptyList()
        return runCatching {
            val array = JSONArray(file.readText())
            (0 until array.length()).mapNotNull { index ->
                val obj = array.optJSONObject(index) ?: return@mapNotNull null
                val kind = RuleKind.fromWire(obj.optString("kind")) ?: return@mapNotNull null
                CustomRule(
                    id = obj.optString("id").ifBlank { UUID.randomUUID().toString() },
                    kind = kind,
                    value = obj.optString("value"),
                    target = obj.optString("target"),
                    enabled = obj.optBoolean("enabled", true),
                    noResolve = obj.optBoolean("noResolve", kind.needsNoResolve),
                    createdAt = obj.optLong("createdAt", 0L)
                )
            }
        }.getOrDefault(emptyList())
    }
}
