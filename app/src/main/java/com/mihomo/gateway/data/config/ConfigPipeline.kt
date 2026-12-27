package com.mihomo.gateway.data.config

import com.mihomo.gateway.data.catalog.NodeCatalogRepository
import com.mihomo.gateway.data.catalog.NodePool
import com.mihomo.gateway.data.policy.DevicePolicyApplier
import com.mihomo.gateway.data.policy.DomainPolicyApplier
import com.mihomo.gateway.data.policy.PolicyRuleCompiler
import com.mihomo.gateway.data.policy.toPolicyRule
import com.mihomo.gateway.data.repo.RuleRepository
import com.mihomo.gateway.data.store.BranchSnapshotStore
import com.mihomo.gateway.data.store.RuleSnapshotStore
import kotlinx.coroutines.CancellationException

/** 一次完整编译产物：配置文本、规则/策略快照与需要记录的分支注入节点。 */
data class CompiledConfig(
    val text: String,
    val ruleLines: List<String>,
    val domainRuleLines: List<String>,
    val device: DeviceContribution,
    val injectedNames: Set<String>
)

/**
 * 规则/设备策略/域名策略/节点池配置编译的唯一入口。
 * 订阅安装与手动应用都走这里，避免两条路径的编译顺序、额外节点和别名列表发生漂移。
 */
class ConfigPipeline(
    private val rules: RuleRepository,
    private val devicePolicies: DevicePolicyApplier,
    private val domainPolicies: DomainPolicyApplier,
    private val nodeCatalog: NodeCatalogRepository,
    private val branchSnapshots: BranchSnapshotStore,
    private val snapshot: RuleSnapshotStore,
    private val domainSnapshot: RuleSnapshotStore
) {

    suspend fun compile(
        baseText: String,
        previousCustomRules: List<String> = emptyList(),
        previousDomainRules: List<String> = emptyList(),
        removeProxyNames: Set<String> = emptySet()
    ): Result<CompiledConfig> {
        return try {
            val pool = nodeCatalog.snapshot()
            branchSnapshots.migrateTemplateAliases(
                aliases = pool.legacyAliases,
                currentDefinitions = pool.definitions,
                currentAliasesByKey = pool.nodes.associate { it.key to it.name }
            )
            val ruleLines = PolicyRuleCompiler.lines(
                rules.rules.value.map { it.toPolicyRule().withCanonicalTarget(pool.legacyAliases) }
            )
            val baseWithRules = ConfigDocument.withCustomRules(
                baseText,
                previousCustomRules,
                ruleLines,
                previousDomainRules
            )
            val device = devicePolicies.renderContribution(baseWithRules).getOrThrow()
            val domain = domainPolicies.renderContribution().getOrThrow()
            val sections = ManagedSections(
                customRuleLines = ruleLines,
                deviceGroups = device.groups,
                deviceSubRules = device.subRules,
                deviceListeners = device.listeners,
                domainGroups = domain.groups,
                domainRules = domain.rules
            )
            val originalNames = ConfigDocument.proxyNames(baseText) - removeProxyNames
            val extraProxies = (pool.definitions.values.toList() + branchSnapshots.proxyDefinitions())
                .filter { proxy ->
                    val name = proxy["name"]?.toString().orEmpty()
                    name.isNotBlank() && name !in originalNames
                }
                .distinctBy { it["name"]?.toString() }
            val poolAliases = pool.nodes
                .filter { it.subscriptionId != pool.templateSubscriptionId }
                .map { it.name }
                .filter { NodePool.isManagedAlias(it) }
            val compiled = ConfigCompiler.compile(
                base = baseText,
                sections = sections,
                previousCustomRules = previousCustomRules,
                previousDomainRules = previousDomainRules,
                extraProxies = extraProxies,
                removeProxyNames = removeProxyNames,
                poolAliasNames = poolAliases
            )
            val injectedNames = extraProxies.mapNotNull { it["name"]?.toString() }.toSet()
            Result.success(
                CompiledConfig(
                    text = compiled,
                    ruleLines = ruleLines,
                    domainRuleLines = domain.rules,
                    device = device,
                    injectedNames = injectedNames
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /** 应用成功后写入规则/域名策略快照；调用顺序由调用方决定以保证与回滚语义一致。 */
    fun writeSnapshots(compiled: CompiledConfig): Result<Unit> {
        val ruleResult = snapshot.write(compiled.ruleLines)
        val domainResult = domainSnapshot.write(compiled.domainRuleLines)
        return if (ruleResult.isFailure || domainResult.isFailure) {
            Result.failure(IllegalStateException("保存规则快照失败"))
        } else {
            Result.success(Unit)
        }
    }

    /** 记录本次注入到配置中的代理名，供下次清理旧注入节点。 */
    fun recordInjected(compiled: CompiledConfig) {
        branchSnapshots.recordInjectedProxyNames(compiled.injectedNames)
    }
}
