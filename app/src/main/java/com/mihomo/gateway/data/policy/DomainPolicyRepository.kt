package com.mihomo.gateway.data.policy

import android.content.Context
import com.mihomo.gateway.core.AppConfig
import com.mihomo.gateway.core.ShellExecutor
import com.mihomo.gateway.data.api.MihomoApi
import com.mihomo.gateway.data.catalog.NodeCatalogRepository
import com.mihomo.gateway.data.catalog.NodeInfo
import com.mihomo.gateway.data.config.DomainPolicyConfig
import com.mihomo.gateway.data.store.SettingsStore
import com.mihomo.gateway.data.tags.NodeTagRepository
import com.mihomo.gateway.model.DeviceSelector
import com.mihomo.gateway.model.DomainPolicy
import com.mihomo.gateway.model.DomainPolicyCodec
import com.mihomo.gateway.model.DomainTargetMode
import com.mihomo.gateway.model.NodeTag
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/** 供订阅安装流程调用：只改 config，不触发重载。 */
interface DomainPolicyApplier {
    suspend fun applyToConfig(): Result<Unit>
}

/**
 * 域名策略：只对普通设备生效（通过 SUB-RULE 隔离），
 * 设备策略设备的 devrule 不包含这些规则。
 */
class DomainPolicyRepository(
    private val context: Context,
    private val settings: SettingsStore,
    private val catalog: NodeCatalogRepository,
    private val tagRepository: NodeTagRepository,
    private val shell: ShellExecutor,
    private val api: MihomoApi,
    private val base: String = AppConfig.BASE_DIR
) : DomainPolicyApplier {

    private val writeMutex = Mutex()

    suspend fun policies(): List<DomainPolicy> =
        DomainPolicyCodec.decode(settings.settings.first().domainPolicies)
            .sortedBy { it.order }

    suspend fun save(policy: DomainPolicy): Result<String> = withContext(Dispatchers.IO) {
        val current = policies()
        val next = current.filterNot { it.id == policy.id } + policy
        val normalized = next.mapIndexed { index, item -> item.copy(order = index) }
        settings.update { it.copy(domainPolicies = DomainPolicyCodec.encode(normalized)) }
        apply().map { "已应用 ${policy.displayName}" }
    }

    suspend fun delete(id: String): Result<String> = withContext(Dispatchers.IO) {
        val current = policies()
        val next = current.filterNot { it.id == id }
            .mapIndexed { index, item -> item.copy(order = index) }
        settings.update { it.copy(domainPolicies = DomainPolicyCodec.encode(next)) }
        apply().map { "已删除域名策略" }
    }

    suspend fun setEnabled(id: String, enabled: Boolean): Result<String> = withContext(Dispatchers.IO) {
        val current = policies()
        val next = current.map { if (it.id == id) it.copy(enabled = enabled) else it }
        settings.update { it.copy(domainPolicies = DomainPolicyCodec.encode(next)) }
        apply().map { if (enabled) "已启用域名策略" else "已停用域名策略" }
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
        apply().map { "顺序已更新" }
    }

    suspend fun apply(): Result<String> = withContext(Dispatchers.IO) {
        val applied = applyToConfig()
        if (applied.isFailure) {
            return@withContext Result.failure(applied.exceptionOrNull()!!)
        }
        if (!coreRunning()) return@withContext Result.success("已写入配置（内核未运行）")
        val reload = api.reloadConfigs()
        if (reload.isFailure) {
            shell.run("cp -f $base/config.yaml.bak.domain $base/config.yaml", 20_000)
            api.reloadConfigs()
            return@withContext Result.failure(
                IllegalStateException("重载失败，已回滚: ${reload.exceptionOrNull()?.message}")
            )
        }
        Result.success("域名策略已生效")
    }

    /** 订阅安装流程使用：只写配置，不 reload。 */
    override suspend fun applyToConfig(): Result<Unit> = withContext(Dispatchers.IO) {
        writeMutex.withLock {
            val original = shell.run("cat $base/config.yaml", 20_000).stdout
            if (original.isBlank()) return@withLock Result.failure(
                IllegalStateException("配置文件为空")
            )

            val policies = policies().filter { it.enabled }
            val allNodes = catalog.nodes()
            val allTags = tagRepository.allTags(allNodes)

            val groupLines = mutableListOf<String>()
            val ruleLines = mutableListOf<String>()

            policies.forEach { policy ->
                val target = resolveTarget(policy, allNodes, allTags) ?: return@forEach
                if (target.groupLine != null) groupLines += target.groupLine
                policy.patterns.forEach { pattern ->
                    pattern.toRule(target.name)?.let { ruleLines += it }
                }
            }

            var text = DomainPolicyConfig.strip(original)
            if (ruleLines.isNotEmpty()) {
                text = DomainPolicyConfig.injectGroups(text, groupLines)
                text = DomainPolicyConfig.injectSubRules(text, ruleLines)
                text = DomainPolicyConfig.injectRule(text)
            }

            if (text.trimEnd('\n') == original.trimEnd('\n')) return@withLock Result.success(Unit)

            val cache = File(context.cacheDir, "config.domain-policy.yaml")
            runCatching { cache.writeText(text) }
                .getOrElse { return@withLock Result.failure(it) }
            val replace = shell.run(
                "cp -f $base/config.yaml $base/config.yaml.bak.domain && " +
                    "cp -f ${cache.absolutePath} $base/config.yaml",
                20_000
            )
            if (replace.code == 0) Result.success(Unit)
            else Result.failure(IllegalStateException("写入配置失败"))
        }
    }

    private data class ResolvedTarget(val name: String, val groupLine: String?)

    private fun resolveTarget(
        policy: DomainPolicy,
        allNodes: List<NodeInfo>,
        allTags: List<NodeTag>
    ): ResolvedTarget? {
        if (policy.patterns.none { it.value.isNotBlank() }) return null
        return when (policy.mode) {
            DomainTargetMode.EXISTING -> {
                val name = policy.existingTarget.trim()
                if (name.isBlank() || name.startsWith("__")) null
                else ResolvedTarget(name, null)
            }
            DomainTargetMode.SELECTOR -> {
                val primary = allNodes.filter { tagRepository.matches(allTags, policy.primary.expr, it) }
                // 域名策略里“回落条件为空”表示不配置回落；主条件为空仍表示全部节点
                val fallback = if (policy.fallback.expr == null) emptyList() else
                    allNodes.filter { tagRepository.matches(allTags, policy.fallback.expr, it) }
                val members = (primary + fallback).map { it.name }
                    .filterNot(::isInfoNode)
                    .distinct()
                if (members.isEmpty()) return null
                val line = groupLine(policy.groupName, members)
                ResolvedTarget(policy.groupName, line)
            }
        }
    }

    private fun groupLine(name: String, members: List<String>): String {
        val proxies = members.joinToString(", ") { "'" + it.replace("'", "''") + "'" }
        return "- { name: $name, type: fallback, proxies: [$proxies], " +
            "url: 'https://www.gstatic.com/generate_204', interval: 300 }"
    }

    private suspend fun coreRunning(): Boolean =
        shell.run("pidof mihomo").stdout.isNotBlank()

    /** 供 UI 预览使用：返回可选的现有目标。 */
    suspend fun existingTargets(): List<String> = withContext(Dispatchers.IO) {
        val proxies = api.proxies().getOrNull().orEmpty()
        buildList {
            add("DIRECT")
            add("REJECT")
            proxies.filter {
                it.name !in HIDDEN_TARGETS &&
                    !isInfoNode(it.name) &&
                    !it.name.startsWith("__dev_") &&
                    !it.name.startsWith("__dom_")
            }.forEach { add(it.name) }
        }.distinct()
    }

    private companion object {
        /** 这些是 mihomo 的子规则控制关键字/内置组，不适合作为普通设备目标。 */
        val HIDDEN_TARGETS = setOf("COMPATIBLE", "PASS", "PASS-RULE", "REJECT-DROP")

        /** 订阅里附带的流量/到期提示不是真实节点。 */
        fun isInfoNode(name: String): Boolean =
            name.startsWith("剩余流量") || name.startsWith("套餐到期")
    }
}
