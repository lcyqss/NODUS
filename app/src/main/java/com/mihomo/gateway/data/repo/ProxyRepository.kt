package com.mihomo.gateway.data.repo

import com.mihomo.gateway.data.api.MihomoApi
import com.mihomo.gateway.data.catalog.NodeCatalogRepository
import com.mihomo.gateway.data.catalog.NodeDisplayNames
import com.mihomo.gateway.data.policy.ProxyCatalog
import com.mihomo.gateway.model.ProxyNode
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 一次 /proxies 查询的结果：原始节点列表 + 节点池映射出的显示名/来源信息。
 * 页面只依赖该快照，不再各自读取 NodeCatalog 并重复处理别名。
 */
data class ProxySnapshot(
    val nodes: List<ProxyNode>,
    val displayNames: Map<String, String> = emptyMap(),
    val sourceNames: Map<String, String> = emptyMap(),
    val sourceSubscriptions: Map<String, String> = emptyMap(),
    val poolKeys: Map<String, String> = emptyMap()
) {
    fun label(raw: String): String =
        displayNames[raw]?.takeIf { it.isNotBlank() } ?: raw

    fun currentNode(): ProxyCatalog.CurrentNode = ProxyCatalog.resolveCurrentNode(nodes)

    fun resolveNodeFromGroup(group: String): String? =
        ProxyCatalog.resolveNodeFromGroup(nodes, group)
}

/**
 * /proxies 的统一取数入口：集中处理短时缓存、节点显示名映射和选择后的缓存失效。
 * TTL 只用于合并短时间内的跨页面重复请求；用户主动刷新可传 force=true。
 */
interface ProxyRepository {
    suspend fun snapshot(force: Boolean = false): Result<ProxySnapshot>
    suspend fun select(group: String, node: String): Result<Unit>
    suspend fun groupDelay(group: String, timeoutMs: Int = 3000): Result<Map<String, Int>>
    fun invalidate()
}

class ProxyRepositoryImpl(
    private val api: MihomoApi,
    private val catalog: NodeCatalogRepository,
    private val ttlMs: Long = 500L,
    private val clock: () -> Long = System::currentTimeMillis
) : ProxyRepository {

    private data class Cached(val at: Long, val snapshot: ProxySnapshot)

    private val mutex = Mutex()
    @Volatile
    private var cached: Cached? = null

    override suspend fun snapshot(force: Boolean): Result<ProxySnapshot> {
        if (!force) {
            cached?.takeIf { clock() - it.at < ttlMs }?.let { return Result.success(it.snapshot) }
        }
        return mutex.withLock {
            if (!force) {
                cached?.takeIf { clock() - it.at < ttlMs }?.let { return@withLock Result.success(it.snapshot) }
            }
            api.proxies().map { nodes ->
                val snapshot = enrich(nodes)
                cached = Cached(clock(), snapshot)
                snapshot
            }
        }
    }

    private suspend fun enrich(nodes: List<ProxyNode>): ProxySnapshot {
        val infos = runCatching { catalog.snapshot().nodes }.getOrNull().orEmpty()
        val infoByName = infos.associateBy { it.name }
        return ProxySnapshot(
            nodes = nodes,
            displayNames = NodeDisplayNames.map(infos),
            sourceNames = infoByName.mapValues { (_, info) -> info.sourceName.ifBlank { info.name } },
            sourceSubscriptions = infoByName.mapValues { (_, info) -> info.subscriptionName },
            poolKeys = infoByName.mapValues { (_, info) -> info.key }
        )
    }

    override suspend fun select(group: String, node: String): Result<Unit> =
        api.select(group, node).onSuccess { invalidate() }

    override suspend fun groupDelay(group: String, timeoutMs: Int): Result<Map<String, Int>> =
        api.groupDelay(group, timeoutMs)

    override fun invalidate() {
        cached = null
    }
}
