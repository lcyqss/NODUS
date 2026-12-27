package com.mihomo.gateway.data.policy

import com.mihomo.gateway.core.AppConfig
import android.content.Context
import com.mihomo.gateway.core.NeighborResolver
import com.mihomo.gateway.core.ShellExecutor
import com.mihomo.gateway.data.api.MihomoApi
import com.mihomo.gateway.data.catalog.DeviceTarget
import com.mihomo.gateway.data.catalog.NodeCatalogRepository
import com.mihomo.gateway.data.catalog.NodeInfo
import com.mihomo.gateway.data.config.DeviceContribution
import com.mihomo.gateway.data.store.BranchIds
import com.mihomo.gateway.data.store.BranchNode
import com.mihomo.gateway.data.store.BranchSnapshot
import com.mihomo.gateway.data.store.BranchSnapshotStore
import com.mihomo.gateway.data.store.SettingsStore
import com.mihomo.gateway.data.tags.NodeTagRepository
import com.mihomo.gateway.model.NodeTag
import com.mihomo.gateway.model.TagExpr
import com.mihomo.gateway.model.DevicePolicy
import com.mihomo.gateway.model.DevicePolicyCodec
import com.mihomo.gateway.model.DeviceRoutingMode
import com.mihomo.gateway.model.DeviceSelector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.yaml.snakeyaml.Yaml
import org.yaml.snakeyaml.constructor.SafeConstructor
import java.io.File

/** 运行期解析结果：策略 + 实际 IP + 命中的节点 + 生成的目标组。 */
data class PolicyRuntime(
    val policy: DevicePolicy,
    val ip: String?,
    val ipv6: String? = null,
    val ipv6s: List<String> = emptyList(),
    val primaryNodes: List<NodeInfo>,
    val fallbackNodes: List<NodeInfo>,
    val targetGroup: String?,
    val error: String?,
    val branchStatus: BranchSnapshot? = null
)

/** 供 ConfigCompiler 生成设备配置片段。 */
interface DevicePolicyApplier {
    /** 纯构建配置片段，供 ConfigCompiler 一次性编译使用。 */
    suspend fun renderContribution(base: String): Result<DeviceContribution>

    /** 写 mac-policy.tsv / direct-dns.txt 等配置外副作用。 */
    suspend fun writeSideEffects(contribution: DeviceContribution): Result<Unit>

    /** 统一 Coordinator 写入后同步已应用 IP 快照，避免 sync 立刻重复写。 */
    suspend fun markApplied()

    /** 配置被外部回滚后调用，让下一次 sync 重新判断。 */
    fun invalidateAppliedState()
}

interface DevicePolicyRepository : DevicePolicyApplier {
    val policies: Flow<List<DevicePolicy>>

    suspend fun runtime(): List<PolicyRuntime>
    suspend fun devices(): List<DeviceTarget>
    suspend fun nodes(): List<NodeInfo>
    suspend fun tags(): List<NodeTag>

    /** 只保存，配置由 ConfigCoordinator 统一应用。 */
    suspend fun save(policy: DevicePolicy): Result<String>

    suspend fun delete(id: String): Result<String>

    /** 按延迟阈值切换优先/回落组（仅 maxDelayMs > 0 的策略）。 */
    suspend fun evaluateRouting(): Result<Int>

    /** 只刷新指定设备策略的枝干节点快照，不影响其他策略。 */
    suspend fun refreshBranchSnapshot(policyId: String): Result<Int>

    /** 设备 IP 变化（DHCP 续租/重连）时自动重建规则；无变化返回 false。 */
    suspend fun ipSyncNeeded(): Result<Boolean>
}

private val IPV4 = Regex("""^(\d{1,3}\.){3}\d{1,3}$""")

/**
 * 保存设备策略：同一 MAC 只保留一条；编辑已有策略（或改到另一已存在 MAC）时保持原列表位置，
 * 避免编辑保存后卡片突然跳到列表末尾。新增策略追加到末尾。
 */
internal fun mergeDevicePolicy(current: List<DevicePolicy>, policy: DevicePolicy): List<DevicePolicy> {
    val anchor = current.indexOfFirst { it.id == policy.id }
        .takeIf { it >= 0 }
        ?: current.indexOfFirst { it.mac.equals(policy.mac, true) }.takeIf { it >= 0 }
    val remaining = current.filterNot { it.id == policy.id || it.mac.equals(policy.mac, true) }
    if (anchor == null) return remaining + policy
    val insertAt = anchor.coerceIn(0, remaining.size)
    return remaining.toMutableList().apply { add(insertAt, policy) }
}

class DevicePolicyRepositoryImpl(
    private val context: Context,
    private val settings: SettingsStore,
    private val catalog: NodeCatalogRepository,
    private val tagRepository: NodeTagRepository,
    private val neighbors: NeighborResolver,
    private val shell: ShellExecutor,
    private val api: MihomoApi,
    private val selectorEvaluator: SelectorEvaluator,
    private val branchStore: BranchSnapshotStore,
    private val base: String = AppConfig.BASE_DIR
) : DevicePolicyRepository {

    /** 上次成功应用的策略状态 key（策略 id → mode/target/ip）；null 表示尚未从磁盘读取。 */
    private var appliedIps: Map<String, String>? = null

    /** 本次 renderContribution 实际写入配置的状态 key，避免 apply 耗时期间 IP 变化导致记录错位。 */
    private var pendingAppliedKeys: Map<String, String>? = null

    private val appliedStateFile: File
        get() = File(context.filesDir, "applied_device_ips.txt")

    override val policies: Flow<List<DevicePolicy>> =
        settings.settings.map { DevicePolicyCodec.decode(it.devicePolicies) }

    override suspend fun nodes(): List<NodeInfo> = catalog.nodes()

    override suspend fun tags(): List<NodeTag> = tagRepository.allTags(catalog.nodes())

    override suspend fun devices(): List<DeviceTarget> = withContext(Dispatchers.IO) {
        neighbors.resolve().values
            .filter { it.mac.isNotBlank() && it.ip.isNotBlank() }
            .groupBy { it.mac.lowercase() }
            .mapNotNull { (mac, list) ->
                val ip = pickIp(list.map { it.ip }) ?: pickIpv6(list.map { it.ip }) ?: return@mapNotNull null
                DeviceTarget(
                    ip = ip,
                    mac = mac,
                    hostname = list.firstNotNullOfOrNull { it.hostname?.takeIf { name -> name.isNotBlank() } }
                )
            }
            .sortedBy { it.ip }
    }

    override suspend fun runtime(): List<PolicyRuntime> = withContext(Dispatchers.IO) {
        val current = settings.settings.first()
        val policies = DevicePolicyCodec.decode(current.devicePolicies)
        if (policies.isEmpty()) return@withContext emptyList()
        val pool = catalog.snapshot()
        val allNodes = pool.nodes
        val allTags = tagRepository.allTags(allNodes)
        val knownTagIds = allTags.map { it.id }.toSet()
        val neighborsByMac = neighbors.resolve().values
            .filter { it.mac.isNotBlank() && it.ip.isNotBlank() }
            .groupBy { it.mac.lowercase() }
        policies.map { policy ->
            // 内置类型标签由当前节点类型动态生成；订阅里暂时没有该类型时视为空匹配，而不是标签被删
            val missingTag = (exprIds(policy.primary.expr) + exprIds(policy.fallback.expr))
                .any { tagId -> tagId !in knownTagIds && !tagId.startsWith("__type_") }
            val (primary, fallback) = resolveBranchNodes(policy, allNodes, allTags, pool)
            val neighborIps = neighborsByMac[policy.mac.lowercase()].orEmpty().map { it.ip }
            val ip = pickIp(neighborIps)
            val ipv6s = pickIpv6All(neighborIps)
            val ipv6 = ipv6s.firstOrNull()
            val error = when {
                !policy.enabled -> null
                allNodes.isEmpty() && current.templateId.isBlank() -> "尚未选择订阅"
                allNodes.isEmpty() -> "订阅节点未加载，请在订阅管理更新"
                missingTag -> "引用的标签已被删除"
                policy.mode != DeviceRoutingMode.DIRECT &&
                    primary.isEmpty() && fallback.isEmpty() -> "没有匹配的节点，将按全局规则转发"
                else -> null
            }
            PolicyRuntime(
                policy = policy,
                ip = ip,
                ipv6 = ipv6,
                ipv6s = ipv6s,
                primaryNodes = primary,
                fallbackNodes = fallback,
                targetGroup = if (error == null && policy.mode != DeviceRoutingMode.DIRECT) {
                    groupTarget(policy, primary, fallback)
                } else null,
                error = error,
                branchStatus = branchStore.get(BranchIds.device(policy.id))
            )
        }
    }

    private fun branchSignature(policy: DevicePolicy): String =
        "${policy.mode}|${policy.primary}|${policy.fallback}|${policy.maxDelayMs}|${policy.enabled}"

    /**
     * 枝干节点解析：签名未变时沿用已应用快照，只有新策略或策略条件变化时才从主干池重新解析。
     * 这样其他订阅更新主干节点不会自动改写现有设备策略的节点集合。
     */
    private fun resolveBranchNodes(
        policy: DevicePolicy,
        allNodes: List<NodeInfo>,
        allTags: List<NodeTag>,
        pool: com.mihomo.gateway.data.catalog.NodePoolSnapshot
    ): Pair<List<NodeInfo>, List<NodeInfo>> {
        if (policy.mode == DeviceRoutingMode.DIRECT) {
            return emptyList<NodeInfo>() to emptyList()
        }
        val signature = branchSignature(policy)
        val branchId = BranchIds.device(policy.id)
        val existing = branchStore.get(branchId)
        if (existing != null && existing.signature == signature &&
            (existing.primary.isNotEmpty() || existing.fallback.isNotEmpty())
        ) {
            return existing.primary.map { it.toNodeInfo() } to existing.fallback.map { it.toNodeInfo() }
        }
        val primary = matchBranchNodes(allNodes, allTags, policy.primary)
        val fallback = if (policy.fallback.expr == null) emptyList() else {
            matchBranchNodes(allNodes, allTags, policy.fallback)
        }
        // 节点池尚未加载时不要写入空快照，避免后续加载后仍被固定为空
        if (allNodes.isNotEmpty()) {
            branchStore.save(
                BranchSnapshot(
                    branchId = branchId,
                    signature = signature,
                    poolRevision = pool.revision,
                    primary = primary.map { it.toBranchNode(pool.definitions) },
                    fallback = fallback.map { it.toBranchNode(pool.definitions) },
                    updatedAt = System.currentTimeMillis(),
                    lastRefreshAt = existing?.lastRefreshAt ?: 0L,
                    cooldownUntil = 0L,
                    refreshAttempts = 0
                )
            )
        }
        return primary to fallback
    }

    private fun matchBranchNodes(
        allNodes: List<NodeInfo>,
        allTags: List<NodeTag>,
        selector: DeviceSelector
    ): List<NodeInfo> = allNodes.filter { node ->
        !ProxyCatalog.isInfoNode(node.name) &&
            tagRepository.matches(allTags, selector.expr, node)
    }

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

    override suspend fun save(policy: DevicePolicy): Result<String> = withContext(Dispatchers.IO) {
        val current = DevicePolicyCodec.decode(settings.settings.first().devicePolicies)
        val list = mergeDevicePolicy(current, policy)
        settings.update { it.copy(devicePolicies = DevicePolicyCodec.encode(list)) }
        Result.success("已保存")
    }

    override suspend fun delete(id: String): Result<String> = withContext(Dispatchers.IO) {
        val current = DevicePolicyCodec.decode(settings.settings.first().devicePolicies)
        settings.update {
            it.copy(devicePolicies = DevicePolicyCodec.encode(current.filterNot { policy -> policy.id == id }))
        }
        branchStore.remove(BranchIds.device(id))
        Result.success("已删除")
    }

    /**
     * 延迟阈值调度：优先组最优延迟超过 maxDelayMs（或无可用节点）时，
     * 把 __dev_ 根组（select）切到回落组；恢复后切回优先组。
     */
    override suspend fun evaluateRouting(): Result<Int> = withContext(Dispatchers.IO) {
        val plans = runtime().filter {
            it.policy.enabled &&
                it.policy.mode != DeviceRoutingMode.DIRECT &&
                it.policy.maxDelayMs > 0 &&
                it.primaryNodes.isNotEmpty() &&
                it.fallbackNodes.isNotEmpty()
        }
        if (plans.isEmpty()) return@withContext Result.success(0)
        if (!coreRunning()) return@withContext Result.success(0)
        val defaultSec = settings.settings.first().policyIntervalSec.coerceIn(30, 300)
        val targets = plans.map { plan ->
            val prefix = groupName(plan.policy)
            SelectorTarget(
                key = "dev:" + plan.policy.id,
                rootGroup = prefix,
                primaryGroup = "${prefix}_p",
                fallbackGroup = "${prefix}_f",
                maxDelayMs = plan.policy.maxDelayMs,
                intervalSec = plan.policy.scheduleIntervalSec
            )
        }
        Result.success(selectorEvaluator.evaluate(targets, defaultSec))
    }

    override suspend fun refreshBranchSnapshot(policyId: String): Result<Int> = withContext(Dispatchers.IO) {
        val current = settings.settings.first()
        val policy = DevicePolicyCodec.decode(current.devicePolicies)
            .firstOrNull { it.id == policyId }
            ?: return@withContext Result.failure(IllegalStateException("策略不存在"))
        if (policy.mode == DeviceRoutingMode.DIRECT) return@withContext Result.success(0)
        val pool = catalog.snapshot()
        val allNodes = pool.nodes
        val allTags = tagRepository.allTags(allNodes)
        val primary = matchBranchNodes(allNodes, allTags, policy.primary.expr)
        val fallback = if (policy.fallback.expr == null) emptyList() else {
            matchBranchNodes(allNodes, allTags, policy.fallback.expr)
        }
        val now = System.currentTimeMillis()
        branchStore.save(
            BranchSnapshot(
                branchId = BranchIds.device(policyId),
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
        // 刷新指定枝干时同时更新已应用节点快照，保留旧节点定义并重置冷却/错误
        Result.success(primary.size + fallback.size)
    }

    private fun matchBranchNodes(
        allNodes: List<NodeInfo>,
        allTags: List<NodeTag>,
        expr: TagExpr?
    ): List<NodeInfo> = allNodes.filter { node ->
        !ProxyCatalog.isInfoNode(node.name) && tagRepository.matches(allTags, expr, node)
    }

    override fun invalidateAppliedState() {
        appliedIps = null
        pendingAppliedKeys = null
        runCatching { appliedStateFile.delete() }
    }

    override suspend fun renderContribution(base: String): Result<DeviceContribution> =
        withContext(Dispatchers.IO) {
            try {
                val validPlans = runtime().filter {
                    it.policy.enabled &&
                        (it.policy.mode == DeviceRoutingMode.DIRECT || it.targetGroup != null)
                }
                val contribution = buildContribution(base, validPlans)
                pendingAppliedKeys = validPlans.associate {
                    it.policy.id to appliedKey(it.ip, it.ipv6s, it.policy.mode, it.targetGroup)
                }
                Result.success(contribution)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    override suspend fun writeSideEffects(contribution: DeviceContribution): Result<Unit> =
        writeMacRules(contribution.macPolicy, contribution.directDns)

    override suspend fun markApplied() {
        val keys = pendingAppliedKeys ?: runtime().filter {
            it.policy.enabled &&
                (it.policy.mode == DeviceRoutingMode.DIRECT || it.targetGroup != null)
        }.associate {
            it.policy.id to appliedKey(it.ip, it.ipv6s, it.policy.mode, it.targetGroup)
        }
        appliedIps = keys
        pendingAppliedKeys = null
        runCatching {
            val obj = JSONObject()
            keys.forEach { (id, key) -> obj.put(id, key) }
            appliedStateFile.writeText(obj.toString())
        }
    }

    private fun readAppliedState(): Map<String, String> = runCatching {
        if (!appliedStateFile.exists()) {
            emptyMap()
        } else {
            val obj = JSONObject(appliedStateFile.readText())
            obj.keys().asSequence().associateWith { obj.optString(it) }
        }
    }.getOrDefault(emptyMap())

    /** 纯构建配置片段，不写盘。 */
    private fun buildContribution(
        original: String,
        validPlans: List<PolicyRuntime>
    ): DeviceContribution {
        val globalRules = parseGlobalRules(original)
        return DevicePolicyCompiler.compile(validPlans, globalRules)
    }

    private val syncMutex = Mutex()

    override suspend fun ipSyncNeeded(): Result<Boolean> = syncMutex.withLock {
        ipSyncNeededLocked()
    }

    private suspend fun ipSyncNeededLocked(): Result<Boolean> = withContext(Dispatchers.IO) {
        if (DevicePolicyCodec.decode(settings.settings.first().devicePolicies).none { it.enabled }) {
            return@withContext Result.success(false)
        }
        val plans = runtime().filter {
            it.policy.enabled &&
                (it.policy.mode == DeviceRoutingMode.DIRECT || it.targetGroup != null)
        }
        if (plans.isEmpty()) return@withContext Result.success(false)
        if (appliedIps == null) appliedIps = readAppliedState()
        val changed = plans.any { appliedIps?.get(it.policy.id) != appliedKey(it.ip, it.ipv6s, it.policy.mode, it.targetGroup) }
        Result.success(changed)
    }
    private fun exprIds(expr: TagExpr?): Set<String> = when (expr) {
        null -> emptySet()
        is TagExpr.Ref -> setOf(expr.tagId)
        is TagExpr.And -> expr.items.flatMap { exprIds(it) }.toSet()
        is TagExpr.Or -> expr.items.flatMap { exprIds(it) }.toSet()
        is TagExpr.Not -> exprIds(expr.item)
    }

    private fun buildGroups(plan: PolicyRuntime): List<String> =
        SelectorCompiler.compile(
            SelectorPlan(
                prefix = groupName(plan.policy),
                primaryNodes = plan.primaryNodes.map { it.name },
                fallbackNodes = plan.fallbackNodes.map { it.name },
                maxDelayMs = plan.policy.maxDelayMs
            )
        ).groups.let(GroupFactory::renderAll)

    private fun groupTarget(
        policy: DevicePolicy,
        primary: List<NodeInfo>,
        fallback: List<NodeInfo>
    ): String? = SelectorCompiler.compile(
        SelectorPlan(
            prefix = groupName(policy),
            primaryNodes = primary.map { it.name },
            fallbackNodes = fallback.map { it.name },
            maxDelayMs = policy.maxDelayMs
        )
    ).target

    private fun groupName(policy: DevicePolicy): String =
        "__dev_" + policySlug(policy.id)

    private fun pickIp(ips: List<String>): String? =
        ips.firstOrNull { IPV4.matches(it) }

    private fun pickIpv6All(ips: List<String>): List<String> =
        ips.filter { it.contains(":") && !it.startsWith("fe80", true) }.distinct()

    private fun pickIpv6(ips: List<String>): String? =
        pickIpv6All(ips).firstOrNull()

    private fun parseGlobalRules(text: String): List<String> = runCatching {
        val root = Yaml(SafeConstructor()).load<Any?>(text) as? Map<*, *> ?: return emptyList()
        (root["rules"] as? List<*>)?.mapNotNull { it?.toString()?.trim()?.takeIf(String::isNotBlank) }
            ?: emptyList()
    }.getOrDefault(emptyList())

    private fun appliedKey(
        ip: String?,
        ipv6s: List<String>,
        mode: DeviceRoutingMode,
        target: String?
    ): String = "${mode.name}|${target.orEmpty()}|${ip.orEmpty()}|${ipv6s.sorted().joinToString(",")}"
    private suspend fun writeMacRules(content: String, directDns: String): Result<Unit> {
        val file = File(context.cacheDir, "mac-policy.tsv")
        val dnsFile = File(context.cacheDir, "direct-dns.txt")
        return runCatching {
            file.writeText(content)
            dnsFile.writeText(directDns)
        }.mapCatching {
            val copy = shell.run(
                "cp -f ${file.absolutePath} $base/mac-policy.tsv && " +
                    "cp -f ${dnsFile.absolutePath} $base/direct-dns.txt",
                10_000
            )
            if (copy.code != 0) error("写入 MAC 策略失败")
            // 内核未运行时不安装防火墙规则；启动时 start.sh 会统一应用新策略文件
            if (coreRunning()) {
                val applied = shell.run("sh $base/apply.sh", 30_000)
                if (applied.code != 0) {
                    error("应用网关规则失败: ${applied.stdout.take(200).ifBlank { "code=${applied.code}" }}")
                }
            }
            Unit
        }
    }

    private suspend fun coreRunning(): Boolean =
        shell.run("pidof mihomo >/dev/null 2>&1 && echo yes || echo no").stdout.trim() == "yes"
}
