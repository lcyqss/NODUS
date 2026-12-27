package com.mihomo.gateway.data.store

import android.content.Context
import com.mihomo.gateway.data.catalog.NodeInfo
import com.mihomo.gateway.data.catalog.NodePool
import org.json.JSONArray
import org.json.JSONObject

/** 一个策略分支已应用的节点引用；definition 用于保留旧版本节点定义，非模板节点刷新后仍可继续工作。 */
data class BranchNode(
    val key: String,
    val alias: String,
    val type: String,
    val sourceName: String = alias,
    val subscriptionId: String = "",
    val subscriptionName: String = "",
    val displayName: String = sourceName,
    val definition: Map<String, Any?>? = null
) {
    fun toNodeInfo(): NodeInfo = NodeInfo(
        name = alias,
        type = type,
        key = key,
        subscriptionId = subscriptionId,
        sourceName = sourceName,
        subscriptionName = subscriptionName,
        displayName = displayName,
        frozenAlias = alias
    )
}

/** 策略分支的已应用节点快照与刷新状态。 */
internal data class BranchAliasMigration(
    val snapshots: List<BranchSnapshot>,
    val definitions: Map<String, Map<String, Any?>>,
    val migrated: Int,
    val changed: Boolean
)

/**
 * 模板别名迁移与快照自愈：
 * - 别名变化且旧定义指纹未变：迁移到新别名并保留旧定义；
 * - 别名变化且旧定义已变化：保留旧别名与旧定义，避免策略跳到新节点；
 * - 旧定义缺失但当前节点池仍存在同一 key：对齐到当前规范别名并补齐定义；
 * - 已不存在且无冻结定义的节点：从快照剔除，避免编译出悬空代理引用。
 */
internal fun migrateBranchSnapshotAliases(
    snapshots: List<BranchSnapshot>,
    aliases: Map<String, String>,
    currentDefinitions: Map<String, Map<String, Any?>>,
    storedDefinitions: Map<String, Map<String, Any?>>,
    currentAliasesByKey: Map<String, String> = emptyMap()
): BranchAliasMigration {
    val definitions = LinkedHashMap<String, Map<String, Any?>>(storedDefinitions)
    var migrated = 0

    fun fingerprint(type: String, definition: Map<String, Any?>): String =
        NodePool.definitionFingerprint(
            definition["type"]?.toString().orEmpty().ifBlank { type },
            definition
        )

    fun migrateNode(node: BranchNode): BranchNode? {
        val stored = definitions[node.alias] ?: node.definition
        val targetAlias = aliases[node.alias] ?: currentAliasesByKey[node.key]
        val current = targetAlias?.let { currentDefinitions[it] }
        if (targetAlias != null && targetAlias != node.alias) {
            when {
                stored != null && current != null &&
                    fingerprint(node.type, stored) == fingerprint(node.type, current) -> {
                    migrated++
                    definitions.putIfAbsent(targetAlias, stored)
                    return node.copy(alias = targetAlias)
                }
                stored == null && current != null -> {
                    // 旧定义已经丢失，但当前节点池仍能按稳定 key 找到它：修复为规范别名
                    migrated++
                    definitions[targetAlias] = current
                    return node.copy(alias = targetAlias)
                }
                stored != null -> {
                    // 定义已变化（或目标暂不可用）：冻结旧别名与旧定义，保持策略不跳变
                    definitions[node.alias] = stored
                    return node
                }
                else -> return null
            }
        }
        if (stored != null) {
            definitions[node.alias] = stored
            return node
        }
        val direct = currentDefinitions[node.alias]
        if (direct != null) {
            definitions[node.alias] = direct
            return node
        }
        return null
    }

    val next = snapshots.map { snapshot ->
        snapshot.copy(
            primary = snapshot.primary.mapNotNull(::migrateNode),
            fallback = snapshot.fallback.mapNotNull(::migrateNode)
        )
    }
    val referenced = next.flatMap { it.nodes }.map { it.alias }.toSet()
    val retained = definitions.filterKeys { it in referenced }
    val changed = next != snapshots || retained != storedDefinitions
    return BranchAliasMigration(next, retained, migrated, changed)
}

data class BranchSnapshot(
    val branchId: String,
    val signature: String,
    val poolRevision: String = "",
    val primary: List<BranchNode> = emptyList(),
    val fallback: List<BranchNode> = emptyList(),
    val updatedAt: Long = 0L,
    val lastRefreshAt: Long = 0L,
    val cooldownUntil: Long = 0L,
    val consecutiveFailures: Int = 0,
    val refreshAttempts: Int = 0,
    val lastError: String = ""
) {
    val nodes: List<BranchNode> get() = primary + fallback
}

/** 枝干快照状态文本；诊断页与策略页共用语义。 */
object BranchSnapshotText {

    fun summary(status: BranchSnapshot, now: Long = System.currentTimeMillis()): String = buildString {
        append("已应用快照 ${status.primary.size}/${status.fallback.size}")
        val remaining = status.cooldownUntil - now
        when {
            remaining > 0 -> {
                val minutes = ((remaining + 59_999L) / 60_000L).coerceAtLeast(1L)
                append(" · 冷却中，约 $minutes 分钟后重试")
            }
            status.lastError.isNotBlank() -> append(" · ${status.lastError}")
            status.lastRefreshAt > 0 -> {
                val time = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
                    .format(java.util.Date(status.lastRefreshAt))
                append(" · 最近刷新 $time")
            }
        }
    }
}

object BranchIds {
    fun device(policyId: String): String = "dev:$policyId"
    fun domain(policyId: String): String = "dom:$policyId"
}

object BranchSnapshotCodec {

    fun encode(list: List<BranchSnapshot>): String {
        val array = JSONArray()
        list.forEach { item -> array.put(encodeSnapshot(item)) }
        return array.toString()
    }

    fun decode(raw: String): List<BranchSnapshot> = runCatching {
        val array = JSONArray(raw)
        (0 until array.length()).mapNotNull { index ->
            array.optJSONObject(index)?.let(::decodeSnapshot)
        }
    }.getOrDefault(emptyList())

    fun encodeDefinitions(definitions: Map<String, Map<String, Any?>>): String {
        val root = JSONObject()
        definitions.forEach { (alias, fields) ->
            root.put(alias, encodeValue(fields))
        }
        return root.toString()
    }

    fun decodeDefinitions(raw: String): Map<String, Map<String, Any?>> = runCatching {
        val root = JSONObject(raw)
        buildMap {
            root.keys().forEach { alias ->
                val value = decodeValue(root.opt(alias)) as? Map<*, *> ?: return@forEach
                put(
                    alias,
                    value.entries.associate { it.key?.toString().orEmpty() to it.value }
                )
            }
        }
    }.getOrDefault(emptyMap())

    private fun encodeSnapshot(item: BranchSnapshot): JSONObject = JSONObject()
        .put("branchId", item.branchId)
        .put("signature", item.signature)
        .put("poolRevision", item.poolRevision)
        .put("primary", encodeNodes(item.primary))
        .put("fallback", encodeNodes(item.fallback))
        .put("updatedAt", item.updatedAt)
        .put("lastRefreshAt", item.lastRefreshAt)
        .put("cooldownUntil", item.cooldownUntil)
        .put("consecutiveFailures", item.consecutiveFailures)
        .put("refreshAttempts", item.refreshAttempts)
        .put("lastError", item.lastError)

    private fun decodeSnapshot(obj: JSONObject): BranchSnapshot? {
        val branchId = obj.optString("branchId")
        if (branchId.isBlank()) return null
        return BranchSnapshot(
            branchId = branchId,
            signature = obj.optString("signature"),
            poolRevision = obj.optString("poolRevision"),
            primary = decodeNodes(obj.optJSONArray("primary")),
            fallback = decodeNodes(obj.optJSONArray("fallback")),
            updatedAt = obj.optLong("updatedAt", 0L),
            lastRefreshAt = obj.optLong("lastRefreshAt", 0L),
            cooldownUntil = obj.optLong("cooldownUntil", 0L),
            consecutiveFailures = obj.optInt("consecutiveFailures", 0),
            refreshAttempts = obj.optInt("refreshAttempts", 0),
            lastError = obj.optString("lastError")
        )
    }

    private fun encodeNodes(nodes: List<BranchNode>): JSONArray {
        val array = JSONArray()
        nodes.forEach { node ->
            val obj = JSONObject()
                .put("key", node.key)
                .put("alias", node.alias)
                .put("type", node.type)
                .put("sourceName", node.sourceName)
                .put("subscriptionId", node.subscriptionId)
                .put("subscriptionName", node.subscriptionName)
                .put("displayName", node.displayName)
            node.definition?.let { obj.put("definition", encodeValue(it)) }
            array.put(obj)
        }
        return array
    }

    private fun decodeNodes(array: JSONArray?): List<BranchNode> {
        if (array == null) return emptyList()
        return (0 until array.length()).mapNotNull { index ->
            val obj = array.optJSONObject(index) ?: return@mapNotNull null
            val alias = obj.optString("alias")
            if (alias.isBlank()) return@mapNotNull null
            val sourceName = obj.optString("sourceName").ifBlank { alias }
            BranchNode(
                key = obj.optString("key").ifBlank { alias },
                alias = alias,
                type = obj.optString("type"),
                sourceName = sourceName,
                subscriptionId = obj.optString("subscriptionId"),
                subscriptionName = obj.optString("subscriptionName"),
                displayName = obj.optString("displayName").ifBlank { sourceName },
                definition = obj.optJSONObject("definition")?.let { decodeValue(it) as? Map<String, Any?> }
            )
        }
    }

    private fun encodeValue(value: Any?): Any? = when (value) {
        is Map<*, *> -> JSONObject().also { obj ->
            value.forEach { (key, item) -> obj.put(key?.toString().orEmpty(), encodeValue(item)) }
        }
        is List<*> -> JSONArray().also { array -> value.forEach { array.put(encodeValue(it)) } }
        else -> value
    }

    private fun decodeValue(value: Any?): Any? {
        if (value == null || value == JSONObject.NULL) return null
        return when (value) {
            is JSONObject -> LinkedHashMap<String, Any?>().also { map ->
                value.keys().forEach { key -> map[key] = decodeValue(value.opt(key)) }
            }
            is JSONArray -> (0 until value.length()).map { decodeValue(value.opt(it)) }
            else -> value
        }
    }
}

/** 持久化每个策略分支的已应用节点快照；订阅主干更新不会直接改写这些快照。 */
class BranchSnapshotStore(context: Context) {

    private var injectedNamesCache: Set<String> = emptySet()
    private var snapshotCache: List<BranchSnapshot>? = null
    private var definitionsCache: MutableMap<String, Map<String, Any?>>? = null
    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .also { injectedNamesCache = it.getStringSet(KEY_INJECTED, emptySet())?.toSet() ?: emptySet() }

    /**
     * 内存缓存避免每次读取都反序列化整份快照表；写入时同步更新缓存。
     * 节点定义集中存于 definitions 表，各枝干只保存节点引用，读取时兼容旧版内嵌定义。
     */
    private fun loadLocked(): List<BranchSnapshot> {
        snapshotCache?.let { return it }
        val defs = BranchSnapshotCodec.decodeDefinitions(prefs.getString(KEY_DEFINITIONS, "{}").orEmpty())
            .toMutableMap()
        val decoded = BranchSnapshotCodec.decode(prefs.getString(KEY, "[]").orEmpty())
        var legacyEmbedded = false
        val stripped = decoded.map { snapshot ->
            fun strip(nodes: List<BranchNode>): List<BranchNode> = nodes.map { node ->
                if (node.definition != null) legacyEmbedded = true
                node.definition?.let { definition -> defs[node.alias] = definition }
                node.copy(definition = null)
            }
            snapshot.copy(primary = strip(snapshot.primary), fallback = strip(snapshot.fallback))
        }
        if (legacyEmbedded) {
            // 旧版快照内嵌定义首次读取后立即迁移到集中定义表，避免下次运行继续重复存储
            prefs.edit()
                .putString(KEY, BranchSnapshotCodec.encode(stripped))
                .putString(KEY_DEFINITIONS, BranchSnapshotCodec.encodeDefinitions(defs))
                .apply()
        }
        definitionsCache = defs
        snapshotCache = stripped
        return stripped
    }

    private fun loadDefinitionsLocked(): MutableMap<String, Map<String, Any?>> {
        loadLocked()
        return definitionsCache ?: mutableMapOf<String, Map<String, Any?>>().also { definitionsCache = it }
    }

    private fun writeLocked(list: List<BranchSnapshot>) {
        val defs = loadDefinitionsLocked()
        val referenced = list.flatMap { it.nodes }.map { it.alias }.toSet()
        val retainedDefs = defs.filterKeys { it in referenced }.toMutableMap()
        definitionsCache = retainedDefs
        val stripped = list.map { snapshot ->
            fun strip(nodes: List<BranchNode>): List<BranchNode> =
                nodes.map { it.copy(definition = null) }
            snapshot.copy(primary = strip(snapshot.primary), fallback = strip(snapshot.fallback))
        }
        snapshotCache = stripped
        prefs.edit()
            .putString(KEY, BranchSnapshotCodec.encode(stripped))
            .putString(KEY_DEFINITIONS, BranchSnapshotCodec.encodeDefinitions(retainedDefs))
            .apply()
    }

    @Synchronized
    fun all(): List<BranchSnapshot> = loadLocked()

    @Synchronized
    fun get(branchId: String): BranchSnapshot? = loadLocked().firstOrNull { it.branchId == branchId }

    @Synchronized
    fun save(snapshot: BranchSnapshot) {
        val current = loadLocked()
        val defs = loadDefinitionsLocked()
        snapshot.nodes.forEach { node ->
            node.definition?.let { definitions -> defs[node.alias] = definitions }
        }
        val next = current.filterNot { it.branchId == snapshot.branchId } + snapshot
        writeLocked(next)
    }

    @Synchronized
    fun remove(branchId: String) {
        writeLocked(loadLocked().filterNot { it.branchId == branchId })
    }

    /** 删除订阅后移除引用了该订阅节点的枝干快照，让这些策略下次从剩余订阅重新解析。 */
    @Synchronized
    fun removeReferencingSubscription(subscriptionId: String): Set<String> {
        val list = loadLocked()
        val affected = list.filter { snapshot ->
            snapshot.nodes.any { it.subscriptionId == subscriptionId }
        }.map { it.branchId }.toSet()
        if (affected.isNotEmpty()) {
            writeLocked(list.filterNot { it.branchId in affected })
        }
        return affected
    }

    /** 清理已不存在策略的孤儿枝干快照（恢复备份、策略删除后调用）。 */
    @Synchronized
    fun retain(branchIds: Set<String>) {
        val list = loadLocked()
        val next = list.filter { it.branchId in branchIds }
        if (next.size != list.size) writeLocked(next)
    }

    @Synchronized
    fun update(branchId: String, block: (BranchSnapshot) -> BranchSnapshot) {
        val list = loadLocked()
        val existing = list.firstOrNull { it.branchId == branchId } ?: return
        writeLocked(list.map { if (it.branchId == branchId) block(existing) else it })
    }

    /** 所有分支引用的集中节点定义表，用于编译影子配置时保留旧节点。 */
    @Synchronized
    fun proxyDefinitions(): List<Map<String, Any?>> {
        return loadDefinitionsLocked().map { (alias, definition) ->
            LinkedHashMap<String, Any?>(definition).also { it["name"] = alias }
        }
    }

    /** 将定义未变化的旧模板别名枝干节点迁移到规范名，并修复缺失定义/悬空节点。 */
    @Synchronized
    fun migrateTemplateAliases(
        aliases: Map<String, String>,
        currentDefinitions: Map<String, Map<String, Any?>>,
        currentAliasesByKey: Map<String, String> = emptyMap()
    ): Int {
        val list = loadLocked()
        val migration = migrateBranchSnapshotAliases(
            snapshots = list,
            aliases = aliases,
            currentDefinitions = currentDefinitions,
            storedDefinitions = loadDefinitionsLocked(),
            currentAliasesByKey = currentAliasesByKey
        )
        if (migration.changed) {
            definitionsCache = migration.definitions.toMutableMap()
            writeLocked(migration.snapshots)
        }
        return migration.migrated
    }

    /** 上次编译时真正注入进配置的分支节点代理名（用于下一次编译清理过期注入）。 */
    @Synchronized
    fun injectedProxyNames(): Set<String> = injectedNamesCache

    @Synchronized
    fun recordInjectedProxyNames(names: Set<String>) {
        injectedNamesCache = names
        prefs.edit().putStringSet(KEY_INJECTED, names).apply()
    }

    companion object {
        private const val PREFS_NAME = "branch_snapshots"
        private const val KEY = "snapshots"
        private const val KEY_DEFINITIONS = "definitions"
        private const val KEY_INJECTED = "injected_proxy_names"
    }
}
