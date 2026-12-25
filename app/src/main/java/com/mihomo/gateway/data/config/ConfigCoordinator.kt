package com.mihomo.gateway.data.config

import com.mihomo.gateway.core.AppConfig
import com.mihomo.gateway.core.ShellExecutor
import com.mihomo.gateway.data.catalog.NodeCatalogRepository
import com.mihomo.gateway.data.catalog.NodePool
import com.mihomo.gateway.data.policy.DevicePolicyApplier
import com.mihomo.gateway.data.policy.PolicyRuleCompiler
import com.mihomo.gateway.data.policy.toPolicyRule
import com.mihomo.gateway.data.policy.DomainPolicyApplier
import com.mihomo.gateway.data.repo.RuleRepository
import com.mihomo.gateway.data.store.BranchSnapshotStore
import com.mihomo.gateway.data.store.RuleSnapshotStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 手动应用入口：规则、设备策略、域名策略一次编译、一次写入、一次 reload。
 *
 * 订阅安装仍由 ProfileRepository 负责下载/切换，但配置编排放这里统一。
 */
class ConfigCoordinator(
    private val shell: ShellExecutor,
    private val rules: RuleRepository,
    private val devicePolicies: DevicePolicyApplier,
    private val domainPolicies: DomainPolicyApplier,
    private val transaction: ConfigTransaction,
    private val snapshot: RuleSnapshotStore,
    private val domainSnapshot: RuleSnapshotStore,
    private val nodeCatalog: NodeCatalogRepository,
    private val branchSnapshots: BranchSnapshotStore,
    private val base: String = AppConfig.BASE_DIR
) {

    suspend fun apply(reason: String): Result<ConfigCommit> = withContext(Dispatchers.IO) {
        try {
            applyLocked(reason)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private suspend fun applyLocked(reason: String): Result<ConfigCommit> {
        val current = shell.run("cat $base/config.yaml 2>/dev/null", 20_000).stdout
        if (current.isBlank()) {
            return Result.failure(IllegalStateException("读取配置失败"))
        }

        val ruleLines = PolicyRuleCompiler.lines(rules.rules.value.map { it.toPolicyRule() })
        val previousRules = snapshot.read()
        val previousDomainRules = domainSnapshot.read()
        val baseWithRules = ConfigDocument.withCustomRules(current, previousRules, ruleLines, previousDomainRules)
        val device = devicePolicies.renderContribution(baseWithRules).getOrElse {
            return Result.failure(it)
        }
        val domain = domainPolicies.renderContribution().getOrElse {
            return Result.failure(it)
        }

        val pool = nodeCatalog.snapshot()
        val previousInjected = branchSnapshots.injectedProxyNames()
        val originalNames = ConfigDocument.proxyNames(current) - previousInjected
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
            base = current,
            sections = ManagedSections(
                customRuleLines = ruleLines,
                deviceGroups = device.groups,
                deviceSubRules = device.subRules,
                deviceListeners = device.listeners,
                domainGroups = domain.groups,
                domainRules = domain.rules
            ),
            previousCustomRules = previousRules,
            previousDomainRules = previousDomainRules,
            extraProxies = extraProxies,
            removeProxyNames = previousInjected,
            poolAliasNames = poolAliases
        )

        val applied = transaction.mutate(
            reason = reason,
            reload = true
        ) { original ->
            if (original.trimEnd() != current.trimEnd()) {
                throw IllegalStateException("配置已被其他操作修改，请重试")
            }
            compiled to Unit
        }
        if (applied.isFailure) {
            return Result.failure(applied.exceptionOrNull()!!)
        }
        branchSnapshots.recordInjectedProxyNames(
            extraProxies.mapNotNull { it["name"]?.toString() }.toSet()
        )

        // 配置已提交/重载：先落新快照，后续副作用失败也不会在下次应用时重复注入规则
        val snapshotWritten = snapshot.write(ruleLines)
        val domainSnapshotWritten = domainSnapshot.write(domain.rules)

        // 配置可能未变化，但设备 IP / direct DNS 仍可能变化
        devicePolicies.writeSideEffects(device).getOrElse {
            return Result.failure(it)
        }
        runCatching { devicePolicies.markApplied() }
        rules.markApplied()
        if (snapshotWritten.isFailure || domainSnapshotWritten.isFailure) {
            return Result.failure(IllegalStateException("保存规则快照失败"))
        }
        return Result.success(applied.getOrThrow().commit)
    }
}
