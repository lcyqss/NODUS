package com.mihomo.gateway.data.catalog

import android.content.Context
import com.mihomo.gateway.data.api.MihomoApi
import com.mihomo.gateway.data.policy.ProxyCatalog
import com.mihomo.gateway.data.store.SettingsStore
import com.mihomo.gateway.model.ProviderInfo
import com.mihomo.gateway.model.ProxyNames
import com.mihomo.gateway.model.ProxyNode
import com.mihomo.gateway.model.SubscriptionCodec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

/** 节点池中的一个节点；name 是编入 mihomo 配置的唯一代理名。 */
data class NodeInfo(
    val name: String,
    val type: String,
    /** 稳定身份：订阅 id + 原始节点名；旧调用方默认退化为 name。 */
    val key: String = name,
    val subscriptionId: String = "",
    val sourceName: String = name,
    val subscriptionName: String = "",
    val displayName: String = sourceName,
    val fromProvider: Boolean = false,
    /** 枝干快照冻结定义时使用的唯一名称；模板本地节点为旧版内部别名。 */
    val frozenAlias: String = name
)

data class NodePoolSnapshot(
    val revision: String = "",
    val templateSubscriptionId: String = "",
    val nodes: List<NodeInfo> = emptyList(),
    /** 需要注入配置的节点定义，key 为内部代理名（模板本地节点为原始名，不会重复注入）。 */
    val definitions: Map<String, Map<String, Any?>> = emptyMap(),
    /** 旧模板内部别名 -> 当前规范节点名，用于兼容已保存的规则/固定目标。 */
    val legacyAliases: Map<String, String> = emptyMap()
) {
    fun canonicalName(raw: String): String = legacyAliases[raw] ?: raw
}

data class DeviceTarget(
    val ip: String,
    val mac: String,
    val hostname: String?
) {
    val display: String
        get() = buildString {
            append(hostname?.takeIf { it.isNotBlank() } ?: mac)
            if (hostname?.isNotBlank() == true) append(" · ").append(mac)
            append(" · ").append(ip)
        }
}

interface NodeCatalogRepository {
    /** 所有订阅的当前可用节点池（模板订阅保留原节点名，其他订阅使用唯一内部别名）。 */
    suspend fun nodes(): List<NodeInfo> = snapshot().nodes

    /** 需要注入基础配置、供非模板订阅节点在 mihomo 中实际可用的代理定义。 */
    suspend fun poolProxies(): List<Map<String, Any?>> = snapshot().definitions.values.toList()

    /** 一次性读取节点、定义与主干版本，避免各调用方看到不同池状态。 */
    suspend fun snapshot(): NodePoolSnapshot
}

class NodeCatalogRepositoryImpl(
    private val context: Context,
    private val settings: SettingsStore,
    private val api: MihomoApi
) : NodeCatalogRepository {

    private val lock = Any()
    private val fileCache = mutableMapOf<String, Pair<String, List<PoolProxyDefinition>>>()
    private var providerNodes: List<NodeInfo> = emptyList()
    private var providerFetchedAt: Long = 0L
    private var providerTemplateId: String = ""

    override suspend fun snapshot(): NodePoolSnapshot = withContext(Dispatchers.IO) {
        val current = settings.settings.first()
        val activeId = current.templateId
        if (activeId.isBlank()) return@withContext NodePoolSnapshot()
        val profiles = SubscriptionCodec.decode(current.subscriptions)
        val nodes = mutableListOf<NodeInfo>()
        val definitions = LinkedHashMap<String, Map<String, Any?>>()
        val legacyAliases = linkedMapOf<String, String>()
        val revisionParts = mutableListOf<String>()
        val knownSourceNames = mutableSetOf<String>()
        profiles.forEach { profile ->
            val isTemplate = profile.id == activeId
            if (!isTemplate && !profile.enabledAsNodeSource) return@forEach
            val parsed = parseCache(profile.id)
            parsed.forEach { definition ->
                knownSourceNames += definition.sourceName
                val fingerprint = NodePool.definitionFingerprint(definition.type, definition.fields)
                val alias = NodePool.alias(
                    profile.id,
                    definition.sourceName,
                    isTemplate,
                    definition.fromProvider,
                    fingerprint
                )
                val frozenAlias = NodePool.legacyAlias(
                    profile.id,
                    definition.sourceName,
                    fingerprint
                )
                val key = NodePool.key(profile.id, definition.sourceName)
                nodes += NodeInfo(
                    name = alias,
                    type = definition.type,
                    key = key,
                    subscriptionId = profile.id,
                    sourceName = definition.sourceName,
                    subscriptionName = profile.name,
                    displayName = if (isTemplate && !definition.fromProvider) {
                        definition.sourceName
                    } else {
                        "${definition.sourceName} · ${profile.name.take(12)}"
                    },
                    fromProvider = definition.fromProvider,
                    frozenAlias = frozenAlias
                )
                definitions[alias] = LinkedHashMap<String, Any?>(definition.fields).also {
                    it["name"] = alias
                }
                if (frozenAlias != alias) legacyAliases[frozenAlias] = alias
                revisionParts += "$key=$alias/${frozenAlias}:${definition.type}:${definition.fields.hashCode()}"
            }
        }
        val existingKeys = nodes.map { it.key }.toSet()
        val existingNames = nodes.map { it.name }.toSet()
        val templateProviders = templateProviderNodes(activeId, knownSourceNames).filter { node ->
            node.key !in existingKeys &&
                node.name !in existingNames &&
                !NodePool.isManagedAlias(node.name)
        }
        nodes += templateProviders
        val distinctNodes = nodes.distinctBy { it.key }
        val revision = digest(
            (revisionParts + templateProviders.map { "${it.key}=${it.name}:${it.type}" })
                .sorted()
                .joinToString("|")
        )
        NodePoolSnapshot(revision, activeId, distinctNodes, definitions, legacyAliases)
    }

    private fun digest(text: String): String = runCatching {
        MessageDigest.getInstance("SHA-256")
            .digest(text.toByteArray(Charsets.UTF_8))
            .take(8)
            .joinToString("") { "%02x".format(it) }
    }.getOrDefault(text.hashCode().toUInt().toString(16))

    private fun cacheFile(subscriptionId: String): File =
        NodePool.cacheFile(context.filesDir, subscriptionId)

    private fun parseCache(subscriptionId: String): List<PoolProxyDefinition> {
        val file = cacheFile(subscriptionId)
        val sidecar = NodePool.providerSidecarFile(context.filesDir, subscriptionId)
        if (!file.exists() && !sidecar.exists()) return emptyList()
        val cacheKey = buildString {
            append(file.absolutePath).append(':').append(file.lastModified()).append(':').append(file.length())
            append('|')
            append(sidecar.absolutePath).append(':').append(sidecar.lastModified()).append(':').append(sidecar.length())
        }
        synchronized(lock) {
            fileCache[subscriptionId]?.let { (key, parsed) ->
                if (key == cacheKey) return parsed
            }
        }
        val local = if (file.exists()) {
            runCatching { NodePoolParser.parse(file.readText()) }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
        val providers = if (sidecar.exists()) {
            runCatching { ProviderCacheCodec.decodeDefinitions(sidecar.readText()) }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
        val parsed = NodePoolParser.mergeDefinitions(local, providers)
        synchronized(lock) {
            fileCache[subscriptionId] = cacheKey to parsed
        }
        return parsed
    }

    private suspend fun templateProviderNodes(
        activeId: String,
        knownSourceNames: Set<String>
    ): List<NodeInfo> {
        val cached = synchronized(lock) {
            if (providerTemplateId == activeId && providerFetchedAt > 0L &&
                System.currentTimeMillis() - providerFetchedAt < PROVIDER_CACHE_MS
            ) {
                providerNodes
            } else {
                null
            }
        }
        if (cached != null) return cached
        val templateText = runCatching {
            cacheFile(activeId).takeIf { it.exists() }?.readText()
        }.getOrNull().orEmpty()
        val configuredProviders = NodePoolParser.providerNames(templateText)
        // 模板本身未声明 proxy-providers 时，运行内核中任何"非别名节点"都属于模板本地节点、
        // 内置伪目标或其它来源，不能当作该订阅的 Provider 节点统计。
        val providers = if (configuredProviders.isEmpty()) {
            emptyList()
        } else {
            api.providers().getOrNull()
        }
        // 这里直接依赖 api 而非 ProxyRepository，避免 ProxyRepository -> NodeCatalog 的循环依赖
        val live = if (configuredProviders.isEmpty()) {
            emptyList()
        } else {
            api.proxies().getOrNull().orEmpty()
        }
        val fetched = filterTemplateProviderProxies(
            live = live,
            providers = providers,
            configuredProviders = configuredProviders,
            knownNames = knownSourceNames
        ).map { proxy ->
            NodeInfo(
                name = proxy.name,
                type = proxy.type.lowercase(),
                key = NodePool.key(activeId, proxy.name),
                subscriptionId = activeId,
                sourceName = proxy.name,
                displayName = proxy.name,
                fromProvider = true
            )
        }
        synchronized(lock) {
            providerNodes = fetched
            providerFetchedAt = System.currentTimeMillis()
            providerTemplateId = activeId
        }
        return fetched
    }

    private companion object {
        const val PROVIDER_CACHE_MS = 30_000L
    }
}

/**
 * 节点显示名解析：内部池别名仅用于 API/规则/收藏键，界面展示统一使用可读的 sourceName。
 * 模板原始节点名不在池索引中时按原名显示。
 */
object NodeDisplayNames {
    fun map(nodes: List<NodeInfo>): Map<String, String> = buildMap {
        nodes.forEach { node ->
            val label = node.displayName.ifBlank { node.sourceName.ifBlank { node.name } }
            if (node.name.isNotBlank()) putIfAbsent(node.name, label)
            if (node.frozenAlias.isNotBlank()) putIfAbsent(node.frozenAlias, label)
        }
    }

    fun resolve(raw: String, names: Map<String, String>): String =
        names[raw]?.takeIf { it.isNotBlank() } ?: raw
}

/**
 * 从运行内核的代理列表中筛选出真正属于模板订阅 Provider 的节点：
 * - 模板配置未声明任何 Provider 时返回空；
 * - Provider 接口可用时，只接受已配置 Provider 且由该接口列出的节点名；
 * - Provider 接口不可用时退回到按名称过滤旧逻辑，但排除内置伪目标、内部组、
 *   信息节点、节点池别名以及任何订阅缓存中已知的本地节点名，避免把旧模板节点误归属。
 */
internal fun filterTemplateProviderProxies(
    live: List<ProxyNode>,
    providers: List<ProviderInfo>?,
    configuredProviders: Set<String>,
    knownNames: Set<String>
): List<ProxyNode> {
    if (configuredProviders.isEmpty()) return emptyList()
    if (providers != null) {
        val providerNodeNames = providers
            .filter { info ->
                configuredProviders.any { configured -> info.name.equals(configured, ignoreCase = true) }
            }
            .flatMap { it.proxyNames }
            .toSet()
        if (providerNodeNames.isEmpty()) return emptyList()
        return live.filter { !it.isGroup && it.name in providerNodeNames && it.name !in knownNames }
    }
    return live.filter { proxy ->
        proxy.name.isNotBlank() &&
            !proxy.isGroup &&
            !ProxyCatalog.isBuiltinTarget(proxy.name) &&
            !ProxyCatalog.isInternalGroup(proxy.name) &&
            !ProxyNames.isInfoNode(proxy.name) &&
            !NodePool.isManagedAlias(proxy.name) &&
            proxy.name !in knownNames
    }
}
