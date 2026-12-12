package com.mihomo.gateway.data.config

import com.mihomo.gateway.core.AppConfig
import com.mihomo.gateway.core.ShellExecutor
import com.mihomo.gateway.data.policy.DevicePolicyApplier
import com.mihomo.gateway.data.policy.PolicyRuleCompiler
import com.mihomo.gateway.data.policy.toPolicyRule
import com.mihomo.gateway.data.policy.DomainPolicyApplier
import com.mihomo.gateway.data.repo.RuleRepository
import com.mihomo.gateway.data.store.RuleSnapshotStore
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
    private val base: String = AppConfig.BASE_DIR
) {

    suspend fun apply(reason: String): Result<ConfigCommit> = withContext(Dispatchers.IO) {
        val current = shell.run("cat $base/config.yaml 2>/dev/null", 20_000).stdout
        if (current.isBlank()) {
            return@withContext Result.failure(IllegalStateException("读取配置失败"))
        }

        val ruleLines = PolicyRuleCompiler.lines(rules.rules.value.map { it.toPolicyRule() })
        val previousRules = snapshot.read()
        val previousDomainRules = domainSnapshot.read()
        val baseWithRules = ConfigDocument.withCustomRules(current, previousRules, ruleLines, previousDomainRules)
        val device = devicePolicies.renderContribution(baseWithRules).getOrElse {
            return@withContext Result.failure(it)
        }
        val domain = domainPolicies.renderContribution().getOrElse {
            return@withContext Result.failure(it)
        }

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
            previousDomainRules = previousDomainRules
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
            return@withContext Result.failure(applied.exceptionOrNull()!!)
        }

        // 配置可能未变化，但设备 IP / direct DNS 仍可能变化
        devicePolicies.writeSideEffects(device).getOrElse {
            return@withContext Result.failure(it)
        }
        runCatching { devicePolicies.markApplied() }
        snapshot.write(ruleLines)
        domainSnapshot.write(domain.rules)
        Result.success(applied.getOrThrow().commit)
    }
}
