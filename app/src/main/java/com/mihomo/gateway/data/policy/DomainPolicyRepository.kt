package com.mihomo.gateway.data.policy

import com.mihomo.gateway.data.catalog.NodeCatalogRepository
import com.mihomo.gateway.data.repo.ProxyRepository
import com.mihomo.gateway.data.catalog.NodeInfo
import com.mihomo.gateway.data.config.DomainContribution
import com.mihomo.gateway.data.store.BranchIds
import com.mihomo.gateway.data.store.BranchNode
import com.mihomo.gateway.data.store.BranchSnapshot
import com.mihomo.gateway.data.store.BranchSnapshotStore
import com.mihomo.gateway.data.store.SettingsStore
import com.mihomo.gateway.data.tags.NodeTagRepository
import com.mihomo.gateway.model.DomainPolicy
import com.mihomo.gateway.model.DomainPolicyCodec
import com.mihomo.gateway.model.DomainTargetMode
import com.mihomo.gateway.model.NodeTag
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/** 供订阅安装流程调用：只改 config，不触发重载。 */
interface DomainPolicyApplier {
    /** 纯构建域名策略片段，供 ConfigCompiler 一次性编译使用。 */
    suspend fun renderContribution(): Result<com.mihomo.gateway.data.config.DomainContribution>

    /** 延迟阈值切换。 */
    suspend fun evaluateRouting(): Result<Int>
}

/** 这些是 mihomo 的子规则控制关键字/内置组，不适合作为普通设备目标。 */
private fun normalizeTarget(raw: String): String = when (raw.trim().lowercase()) {
    "direct" -> "DIRECT"
    "reject" -> "REJECT"
    "global" -> "GLOBAL"
    else -> raw.trim()
}

/** 保存前的纯校验，便于单元测试。 */
internal fun validateDomainPolicy(policy: DomainPolicy): String? {
    if (policy.patterns.isEmpty()) return "至少填写一个域名"
    policy.patterns.forEach { pattern ->
        val value = pattern.value
        if (value.isBlank()) return "域名不能为空"
        if (value.any { it.isWhitespace() }) return "域名不能包含空格：$value"
        if (value.contains(',')) return "域名不能包含逗号：$value"
        if (value.contains('*')) return "暂不支持通配符：$value"
        if (value.contains('/') || value.contains("://")) return "只填写域名，不要带路径：$value"
    }
    if (policy.mode == DomainTargetMode.EXISTING) {
        val target = policy.existingTarget.trim()
        if (target.isBlank()) return "请选择目标"
        if (target.startsWith("__")) return "不能选择内部策略组"
        if (ProxyCatalog.isHiddenTarget(target)) {
            return "该目标不能用于域名策略：$target"
        }
        if (target.contains(',') || target.any { it.isISOControl() }) return "目标名称不合法"
    }
    return null
}

/** 保存时保持已有策略的位置，新策略追加到末尾。 */
internal fun mergeDomainPolicies(current: List<DomainPolicy>, policy: DomainPolicy): List<DomainPolicy> {
    val index = current.indexOfFirst { it.id == policy.id }
    val next = if (index >= 0) {
        current.toMutableList().also { it[index] = policy }
    } else {
        current + policy
    }
    return next.mapIndexed { i, item -> item.copy(order = i) }
}

/**
 * 域名策略：只对普通设备生效（通过 SUB-RULE 隔离），
 * 设备策略设备的 devrule 不包含这些规则。
 */
class DomainPolicyRepository(
    private val settings: SettingsStore,
    private val catalog: NodeCatalogRepository,
    private val tagRepository: NodeTagRepository,
    private val proxies: ProxyRepository,
    private val selectorEvaluator: SelectorEvaluator,
    private val branchStore: BranchSnapshotStore
) : DomainPolicyApplier {

    suspend fun policies(): List<DomainPolicy> =
        DomainPolicyCodec.decode(settings.settings.first().domainPolicies)
            .sortedBy { it.order }

    suspend fun save(policy: DomainPolicy): Result<String> = withContext(Dispatchers.IO) {
        val aliases = try {
            catalog.snapshot().legacyAliases
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyMap()
        }
        val cleaned = policy.copy(
            existingTarget = normalizeTarget(policy.existingTarget).let { aliases[it] ?: it },
            patterns = policy.patterns
                .map { it.copy(value = it.value.trim().trimStart('.')) }
                .distinctBy { it.kind.wire to it.value.lowercase() }
        )
        validateDomainPolicy(cleaned)?.let { return@withContext Result.failure(IllegalStateException(it)) }

        val current = policies()
        val next = mergeDomainPolicies(current, cleaned)
        settings.update { it.copy(domainPolicies = DomainPolicyCodec.encode(next)) }
        Result.success("已保存")
    }

    suspend fun delete(id: String): Result<String> = withContext(Dispatchers.IO) {
        val current = policies()
        val next = current.filterNot { it.id == id }
            .mapIndexed { index, item -> item.copy(order = index) }
        settings.update { it.copy(domainPolicies = DomainPolicyCodec.encode(next)) }
        branchStore.remove(BranchIds.domain(id))
        Result.success("已保存")
    }

    suspend fun setEnabled(id: String, enabled: Boolean): Result<String> = withContext(Dispatchers.IO) {
        val current = policies()
        val next = current.map { if (it.id == id) it.copy(enabled = enabled) else it }
        settings.update { it.copy(domainPolicies = DomainPolicyCodec.encode(next)) }
        Result.success("已保存")
    }

    suspend fun move(id: String, up: Boolean): Result<String> = withContext(Dispatchers.IO) {
        val current = policies().toMutableList()
        val index = current.indexOfFirst { it.id == id }
        if (index < 0) return@withContext Result.failure(IllegalStateException("策略不存在"))
        val target = if (up) index - 1 else index + 1
        if (target !in current.indices) return@withContext Result.success("顺序未变")
        val item = current.removeAt(index)
        current.add(target, item)
        val next = current.mapIndexed { i, p -> p.copy(order = i) }
        settings.update { it.copy(domainPolicies = DomainPolicyCodec.encode(next)) }
        Result.success("已保存")
    }

    override suspend fun evaluateRouting(): Result<Int> = withContext(Dispatchers.IO) {
        try {
            val policies = policies().filter { it.enabled && it.mode == DomainTargetMode.SELECTOR && it.maxDelayMs > 0 }
            if (policies.isEmpty()) return@withContext Result.success(0)
            val pool = catalog.snapshot()
            val allNodes = pool.nodes
            val allTags = tagRepository.allTags(allNodes)
            val targets = policies.mapNotNull { policy ->
                val resolved = resolveTarget(policy, allNodes, allTags, pool) ?: return@mapNotNull null
                if (resolved.primaryNodes.isEmpty() || resolved.fallbackNodes.isEmpty()) return@mapNotNull null
                SelectorTarget(
                    key = "dom:" + policy.id,
                    rootGroup = policy.groupName,
                    primaryGroup = policy.groupName + SelectorCompiler.PRIMARY_SUFFIX,
                    fallbackGroup = policy.groupName + SelectorCompiler.FALLBACK_SUFFIX,
                    maxDelayMs = policy.maxDelayMs,
                    intervalSec = policy.scheduleIntervalSec
                )
            }
            if (targets.isEmpty()) return@withContext Result.success(0)
            val defaultSec = settings.settings.first().policyIntervalSec.coerceIn(30, 300)
            Result.success(selectorEvaluator.evaluate(targets, defaultSec))
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun renderContribution(): Result<com.mihomo.gateway.data.config.DomainContribution> =
        try {
            val policies = policies().filter { it.enabled }
            // 节点/标签读取失败必须中止应用，不能当成空结果把域名策略静默清空
            val pool = catalog.snapshot()
            val allNodes = pool.nodes
            val allTags = tagRepository.allTags(allNodes)
            val resolved = policies.mapNotNull { resolveTarget(it, allNodes, allTags, pool) }
            Result.success(DomainPolicyCompiler.compile(resolved))
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }

    private fun resolveTarget(
        policy: DomainPolicy,
        allNodes: List<NodeInfo>,
        allTags: List<NodeTag>,
        pool: com.mihomo.gateway.data.catalog.NodePoolSnapshot
    ): ResolvedDomainTarget? {
        if (policy.patterns.none { it.value.isNotBlank() }) return null
        return when (policy.mode) {
            DomainTargetMode.EXISTING -> {
                val raw = normalizeTarget(policy.existingTarget)
                val name = pool.canonicalName(raw)
                if (name.isBlank() || name.startsWith("__")) null
                else ResolvedDomainTarget(policy, name)
            }
            DomainTargetMode.SELECTOR -> {
                val signature = branchSignature(policy)
                val branchId = BranchIds.domain(policy.id)
                val existing = branchStore.get(branchId)
                if (existing != null && existing.signature == signature &&
                    (existing.primary.isNotEmpty() || existing.fallback.isNotEmpty())
                ) {
                    return ResolvedDomainTarget(
                        policy,
                        policy.groupName,
                        existing.primary.map { it.toNodeInfo().name },
                        existing.fallback.map { it.toNodeInfo().name }
                    )
                }
                val primary = allNodes.filter { tagRepository.matches(allTags, policy.primary.expr, it) }
                // 回落条件为空 = 不启用回落
                val fallback = if (policy.fallback.expr == null) emptyList() else
                    allNodes.filter { tagRepository.matches(allTags, policy.fallback.expr, it) }
                val primaryNodes = primary.map { it.name }
                    .filter { it.isNotBlank() }
                    .filterNot { ProxyCatalog.isInfoNode(it) }
                    .distinct()
                val fallbackNodes = fallback.map { it.name }
                    .filter { it.isNotBlank() }
                    .filterNot { ProxyCatalog.isInfoNode(it) }
                    .distinct()
                if (primaryNodes.isEmpty() && fallbackNodes.isEmpty()) return null
                if (allNodes.isNotEmpty()) {
                    branchStore.save(
                        BranchSnapshot(
                            branchId = branchId,
                            signature = signature,
                            poolRevision = pool.revision,
                            primary = primary.map { it.toBranchNode(pool.definitions) },
                            fallback = fallback.map { it.toBranchNode(pool.definitions) },
                            updatedAt = System.currentTimeMillis(),
                            lastRefreshAt = existing?.lastRefreshAt ?: 0L
                        )
                    )
                }
                ResolvedDomainTarget(policy, policy.groupName, primaryNodes, fallbackNodes)
            }
        }
    }

    private fun branchSignature(policy: DomainPolicy): String =
        "${policy.mode}|${policy.primary}|${policy.fallback}|${policy.maxDelayMs}|${policy.enabled}"

    private fun NodeInfo.toBranchNode(definitions: Map<String, Map<String, Any?>>): BranchNode =
        BranchNode(
            key = key,
            alias = frozenAlias,
            type = type,
            sourceName = sourceName,
            subscriptionId = subscriptionId,
            subscriptionName = subscriptionName,
            displayName = displayName,
            definition = definitions[name]
        )

    /** 只刷新指定域名策略的枝干节点快照，不影响其他策略。 */
    suspend fun refreshBranchSnapshot(policyId: String): Result<Int> = withContext(Dispatchers.IO) {
        val policy = policies().firstOrNull { it.id == policyId }
            ?: return@withContext Result.failure(IllegalStateException("策略不存在"))
        if (policy.mode != DomainTargetMode.SELECTOR) return@withContext Result.success(0)
        val pool = catalog.snapshot()
        val allNodes = pool.nodes
        val allTags = tagRepository.allTags(allNodes)
        val primary = allNodes.filter { tagRepository.matches(allTags, policy.primary.expr, it) }
        val fallback = if (policy.fallback.expr == null) emptyList() else
            allNodes.filter { tagRepository.matches(allTags, policy.fallback.expr, it) }
        val now = System.currentTimeMillis()
        if (allNodes.isNotEmpty()) {
            branchStore.save(
                BranchSnapshot(
                    branchId = BranchIds.domain(policyId),
                    signature = branchSignature(policy),
                    poolRevision = pool.revision,
                    primary = primary.map { it.toBranchNode(pool.definitions) },
                    fallback = fallback.map { it.toBranchNode(pool.definitions) },
                    updatedAt = now,
                    lastRefreshAt = now,
                    cooldownUntil = 0L,
                    consecutiveFailures = 0,
                    refreshAttempts = 0,
                    lastError = ""
                )
            )
        }
        Result.success(primary.size + fallback.size)
    }

    suspend fun existingTargets(): List<String> = withContext(Dispatchers.IO) {
        val liveNodes = proxies.snapshot().getOrNull()?.nodes.orEmpty()
        buildList {
            add("DIRECT")
            add("REJECT")
            liveNodes.filter { ProxyCatalog.isSelectableTarget(it.name) }.forEach { add(it.name) }
        }.distinct()
    }

}
