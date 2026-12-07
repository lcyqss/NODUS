package com.mihomo.gateway.data.policy

import android.content.Context
import com.mihomo.gateway.core.AppConfig
import com.mihomo.gateway.core.ShellExecutor
import com.mihomo.gateway.data.api.MihomoApi
import com.mihomo.gateway.data.catalog.NodeCatalogRepository
import com.mihomo.gateway.data.catalog.NodeInfo
import com.mihomo.gateway.data.config.ConfigWriteLock
import com.mihomo.gateway.data.config.DomainPolicyConfig
import com.mihomo.gateway.data.store.SettingsStore
import com.mihomo.gateway.data.tags.NodeTagRepository
import com.mihomo.gateway.model.DomainPolicy
import com.mihomo.gateway.model.DomainPolicyCodec
import com.mihomo.gateway.model.DomainTargetMode
import com.mihomo.gateway.model.NodeTag
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/** 供订阅安装流程调用：只改 config，不触发重载。 */
interface DomainPolicyApplier {
    suspend fun applyToConfig(): Result<Unit>
}

/** 这些是 mihomo 的子规则控制关键字/内置组，不适合作为普通设备目标。 */
internal val HIDDEN_DOMAIN_TARGETS = setOf("COMPATIBLE", "PASS", "PASS-RULE", "REJECT-DROP")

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
        if (target in HIDDEN_DOMAIN_TARGETS) {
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
    private val context: Context,
    private val settings: SettingsStore,
    private val catalog: NodeCatalogRepository,
    private val tagRepository: NodeTagRepository,
    private val shell: ShellExecutor,
    private val api: MihomoApi,
    private val base: String = AppConfig.BASE_DIR
) : DomainPolicyApplier {

    suspend fun policies(): List<DomainPolicy> =
        DomainPolicyCodec.decode(settings.settings.first().domainPolicies)
            .sortedBy { it.order }

    suspend fun save(policy: DomainPolicy): Result<String> = withContext(Dispatchers.IO) {
        val cleaned = policy.copy(
            existingTarget = normalizeTarget(policy.existingTarget),
            patterns = policy.patterns
                .map { it.copy(value = it.value.trim().trimStart('.')) }
                .distinctBy { it.kind.wire to it.value.lowercase() }
        )
        validateDomainPolicy(cleaned)?.let { return@withContext Result.failure(IllegalStateException(it)) }

        val current = policies()
        val next = mergeDomainPolicies(current, cleaned)
        settings.update { it.copy(domainPolicies = DomainPolicyCodec.encode(next)) }
        apply().map { "已应用 ${cleaned.displayName}" }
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
        ConfigWriteLock.mutex.withLock {
            val original = shell.run("cat $base/config.yaml", 20_000).stdout
            if (original.isBlank()) return@withLock Result.failure(
                IllegalStateException("配置文件为空")
            )

            val policies = policies().filter { it.enabled }
            val allNodes = runCatching { catalog.nodes() }.getOrElse { emptyList() }
            val allTags = runCatching { tagRepository.allTags(allNodes) }.getOrElse { emptyList() }

            val groupLines = mutableListOf<String>()
            val ruleLines = mutableListOf<String>()

            policies.forEach { policy ->
                val target = resolveTarget(policy, allNodes, allTags) ?: return@forEach
                val policyRules = policy.patterns.mapNotNull { it.toRule(target.name) }
                if (policyRules.isEmpty()) return@forEach
                if (target.groupLine != null) groupLines += target.groupLine
                ruleLines += policyRules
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
                val name = normalizeTarget(policy.existingTarget)
                if (name.isBlank() || name.startsWith("__")) null
                else ResolvedTarget(name, null)
            }
            DomainTargetMode.SELECTOR -> {
                val primary = allNodes.filter { tagRepository.matches(allTags, policy.primary.expr, it) }
                // 域名策略里“回落条件为空”表示不配置回落；主条件为空仍表示全部节点
                val fallback = if (policy.fallback.expr == null) emptyList() else
                    allNodes.filter { tagRepository.matches(allTags, policy.fallback.expr, it) }
                val members = (primary + fallback).map { it.name }
                    .filter { it.isNotBlank() }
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
                it.name.isNotBlank() &&
                    it.name !in HIDDEN_DOMAIN_TARGETS &&
                    !isInfoNode(it.name) &&
                    !it.name.startsWith("__dev_") &&
                    !it.name.startsWith("__dom_")
            }.forEach { add(it.name) }
        }.distinct()
    }

    private companion object {
        /** 订阅里附带的流量/到期提示不是真实节点。 */
        fun isInfoNode(name: String): Boolean =
            name.startsWith("剩余流量") || name.startsWith("套餐到期")
    }
}
