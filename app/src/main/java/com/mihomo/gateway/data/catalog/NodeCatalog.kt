package com.mihomo.gateway.data.catalog

import android.content.Context
import com.mihomo.gateway.data.api.MihomoApi
import com.mihomo.gateway.data.store.SettingsStore
import com.mihomo.gateway.model.ProxyNames
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.yaml.snakeyaml.Yaml
import org.yaml.snakeyaml.constructor.SafeConstructor
import java.io.File

/** 订阅里的一个节点（只读元数据）。 */
data class NodeInfo(
    val name: String,
    val type: String
)

/** 当前在线/曾出现过的客户端设备。 */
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
    /** 当前生效订阅里的节点（来自缓存 YAML），没有订阅时为空。 */
    suspend fun nodes(): List<NodeInfo>
}

class NodeCatalogRepositoryImpl(
    private val context: Context,
    private val settings: SettingsStore,
    private val api: MihomoApi
) : NodeCatalogRepository {

    private data class Parsed(val nodes: List<NodeInfo>, val hasProviders: Boolean)

    private val lock = Any()
    private var cacheKey: String? = null
    private var cached: List<NodeInfo> = emptyList()
    private var cachedHasProviders: Boolean = false
    private var providerNodes: List<NodeInfo> = emptyList()
    private var providerFetchedAt: Long = 0L

    override suspend fun nodes(): List<NodeInfo> = withContext(Dispatchers.IO) {
        val activeId = settings.settings.first().activeSubId
        if (activeId.isBlank()) return@withContext emptyList()
        val file = File(File(context.filesDir, "profiles"), "${com.mihomo.gateway.model.SubscriptionCodec.cacheId(activeId)}.yaml")
        if (!file.exists()) return@withContext emptyList()
        val key = "${file.absolutePath}:${file.lastModified()}:${file.length()}"
        val local: List<NodeInfo>
        val hasProviders: Boolean
        synchronized(lock) {
            if (key != cacheKey) {
                val parsed = parse(file.readText())
                cacheKey = key
                cached = parsed.nodes
                cachedHasProviders = parsed.hasProviders
                providerNodes = emptyList()
                providerFetchedAt = 0L
            }
            local = cached
            hasProviders = cachedHasProviders
        }
        if (!hasProviders) return@withContext local
        // proxy-providers 的节点不在订阅 YAML 内，通过本机内核 API 补齐（短缓存避免频繁请求）
        val now = System.currentTimeMillis()
        val remote = synchronized(lock) {
            if (providerFetchedAt > 0L && now - providerFetchedAt < PROVIDER_CACHE_MS) {
                providerNodes
            } else {
                null
            }
        }
        val mergedProviders = remote ?: runCatching {
            api.proxies().getOrNull().orEmpty()
                .filter { !it.isGroup && !ProxyNames.isInfoNode(it.name) && it.name.isNotBlank() }
                .map { NodeInfo(it.name, it.type.lowercase()) }
                .filter { node -> local.none { it.name == node.name } }
        }.getOrDefault(emptyList()).also { fetched ->
            synchronized(lock) {
                providerNodes = fetched
                providerFetchedAt = System.currentTimeMillis()
            }
        }
        local + mergedProviders
    }

    private fun parse(text: String): Parsed {
        val root = runCatching {
            Yaml(SafeConstructor()).load<Any?>(text) as? Map<*, *>
        }.getOrNull() ?: return Parsed(emptyList(), false)
        val proxies = root["proxies"] as? List<*> ?: emptyList<Any?>()
        val nodes = proxies.mapNotNull { item ->
            val map = item as? Map<*, *> ?: return@mapNotNull null
            val name = map["name"]?.toString()?.trim().orEmpty()
            if (name.isBlank()) return@mapNotNull null
            NodeInfo(
                name = name,
                type = map["type"]?.toString()?.lowercase().orEmpty(),
            )
        }
        val providers = root["proxy-providers"] as? Map<*, *>
        return Parsed(nodes, providers != null && providers.isNotEmpty())
    }

    private companion object {
        const val PROVIDER_CACHE_MS = 30_000L
    }
}