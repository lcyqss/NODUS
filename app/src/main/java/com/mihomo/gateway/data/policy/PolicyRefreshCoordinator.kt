package com.mihomo.gateway.data.policy

import com.mihomo.gateway.data.api.MihomoApi
import com.mihomo.gateway.data.config.ConfigCoordinator
import com.mihomo.gateway.data.repo.ProfileRepository
import com.mihomo.gateway.data.store.BranchIds
import com.mihomo.gateway.data.store.BranchSnapshot
import com.mihomo.gateway.data.store.BranchSnapshotStore
import com.mihomo.gateway.data.store.SettingsStore
import com.mihomo.gateway.model.DevicePolicyCodec
import com.mihomo.gateway.model.DeviceRoutingMode
import com.mihomo.gateway.model.DomainPolicyCodec
import com.mihomo.gateway.model.DomainTargetMode
import com.mihomo.gateway.model.SubscriptionCodec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext

enum class BranchKind { DEVICE, DOMAIN }

data class BranchRefreshTarget(
    val branchId: String,
    val kind: BranchKind,
    val policyId: String,
    val rootGroup: String,
    val primaryGroup: String,
    val fallbackGroup: String,
    val maxDelayMs: Int,
    val intervalSec: Int
)

/** 枝干刷新策略常量，独立出来便于单元测试与后续调整。 */
object BranchRefreshPolicy {
    const val FAILURE_THRESHOLD = 2
    const val GLOBAL_CYCLE_GAP_MS = 30_000L
    private val BACKOFF_MS = longArrayOf(60_000L, 5 * 60_000L, 15 * 60_000L, 60 * 60_000L)

    fun backoffMs(attempt: Int): Long {
        val index = (attempt - 1).coerceAtLeast(0).coerceAtMost(BACKOFF_MS.lastIndex)
        return BACKOFF_MS[index]
    }
}

/**
 * 枝干可用性监控与定向恢复：
 * - 各分支只按自己的 maxDelayMs / 探测间隔判断是否可用；
 * - 连续失败达到阈值后，只刷新该分支已应用节点涉及的订阅；
 * - 一轮完整刷新后仍不可用则进入指数退避冷却并持久化，避免反复更新订阅；
 * - 同一时间只允许一个刷新循环，多个分支失败不会形成并发风暴。
 */
class PolicyRefreshCoordinator(
    private val settings: SettingsStore,
    private val branchStore: BranchSnapshotStore,
    private val devicePolicies: DevicePolicyRepository,
    private val domainPolicies: DomainPolicyRepository,
    private val configCoordinator: ConfigCoordinator,
    private val profiles: ProfileRepository,
    private val api: MihomoApi,
    private val clock: () -> Long = System::currentTimeMillis
) {

    private val probeLock = Any()
    private val lastProbeAt = mutableMapOf<String, Long>()
    private val cycleMutex = Mutex()
    @Volatile
    private var lastCycleAt = 0L

    suspend fun evaluateAndRefresh(): Result<Int> = withContext(Dispatchers.IO) {
        try {
            if (api.version().isFailure) return@withContext Result.success(0)
            pruneOrphanSnapshots()
            val now = clock()
            val defaultIntervalSec = settings.settings.first().policyIntervalSec.coerceIn(30, 300)
            var refreshed = 0
            for (target in collectTargets()) {
                val interval = target.intervalSec.takeIf { it > 0 } ?: defaultIntervalSec
                if (!shouldProbe(target.branchId, now, interval)) continue
                var snapshot = branchStore.get(target.branchId)
                if (snapshot == null) {
                    refreshRepositoryBranch(target)
                    snapshot = branchStore.get(target.branchId) ?: continue
                }
                val available = probeAvailability(target, snapshot) ?: continue
                if (available) {
                    if (snapshot.consecutiveFailures != 0 || snapshot.cooldownUntil != 0L ||
                        snapshot.refreshAttempts != 0 || snapshot.lastError.isNotBlank()
                    ) {
                        branchStore.update(target.branchId) {
                            it.copy(
                                consecutiveFailures = 0,
                                cooldownUntil = 0L,
                                refreshAttempts = 0,
                                lastError = ""
                            )
                        }
                    }
                    continue
                }
                val failures = snapshot.consecutiveFailures + 1
                branchStore.update(target.branchId) {
                    it.copy(
                        consecutiveFailures = failures,
                        lastError = "连续 $failures 次探测无可用节点"
                    )
                }
                if (failures >= BranchRefreshPolicy.FAILURE_THRESHOLD && now >= snapshot.cooldownUntil) {
                    if (refreshBranch(target, snapshot, now)) refreshed++
                }
            }
            Result.success(refreshed)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /** 手动刷新后立即探测一次指定枝干；true=可用，false=不可用，null=无法探测。 */
    suspend fun probeBranchNow(branchId: String): Boolean? = withContext(Dispatchers.IO) {
        try {
            val target = collectTargets().firstOrNull { it.branchId == branchId } ?: return@withContext null
            val snapshot = branchStore.get(branchId) ?: return@withContext null
            synchronized(probeLock) { lastProbeAt[branchId] = clock() }
            val available = probeAvailability(target, snapshot)
            when (available) {
                true -> branchStore.update(branchId) {
                    it.copy(
                        consecutiveFailures = 0,
                        cooldownUntil = 0L,
                        refreshAttempts = 0,
                        lastError = ""
                    )
                }
                false -> branchStore.update(branchId) {
                    it.copy(
                        consecutiveFailures = maxOf(it.consecutiveFailures, 1),
                        lastError = "手动探测：当前无可用节点"
                    )
                }
                null -> branchStore.update(branchId) {
                    it.copy(lastError = "手动探测失败：内核或 API 无响应")
                }
            }
            available
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    /** 清理已不存在策略或已改为无需枝干模式的旧快照。 */
    suspend fun pruneOrphanSnapshots() {
        val current = settings.settings.first()
        val valid = buildSet {
            DevicePolicyCodec.decode(current.devicePolicies)
                .filter { it.mode != DeviceRoutingMode.DIRECT }
                .forEach { add(BranchIds.device(it.id)) }
            DomainPolicyCodec.decode(current.domainPolicies)
                .filter { it.mode == DomainTargetMode.SELECTOR }
                .forEach { add(BranchIds.domain(it.id)) }
        }
        branchStore.retain(valid)
    }

    private suspend fun collectTargets(): List<BranchRefreshTarget> {
        val current = settings.settings.first()
        val devices = DevicePolicyCodec.decode(current.devicePolicies)
            .filter { it.enabled && it.mode != DeviceRoutingMode.DIRECT }
            .map { policy ->
                val root = "__dev_" + policySlug(policy.id)
                BranchRefreshTarget(
                    branchId = BranchIds.device(policy.id),
                    kind = BranchKind.DEVICE,
                    policyId = policy.id,
                    rootGroup = root,
                    primaryGroup = root + SelectorCompiler.PRIMARY_SUFFIX,
                    fallbackGroup = root + SelectorCompiler.FALLBACK_SUFFIX,
                    maxDelayMs = policy.maxDelayMs,
                    intervalSec = policy.scheduleIntervalSec
                )
            }
        val domains = domainPolicies.policies()
            .filter { it.enabled && it.mode == DomainTargetMode.SELECTOR }
            .map { policy ->
                BranchRefreshTarget(
                    branchId = BranchIds.domain(policy.id),
                    kind = BranchKind.DOMAIN,
                    policyId = policy.id,
                    rootGroup = policy.groupName,
                    primaryGroup = policy.groupName + SelectorCompiler.PRIMARY_SUFFIX,
                    fallbackGroup = policy.groupName + SelectorCompiler.FALLBACK_SUFFIX,
                    maxDelayMs = policy.maxDelayMs,
                    intervalSec = policy.scheduleIntervalSec
                )
            }
        return devices + domains
    }

    private fun shouldProbe(branchId: String, now: Long, intervalSec: Int): Boolean {
        synchronized(probeLock) {
            val previous = lastProbeAt[branchId] ?: 0L
            if (now - previous < intervalSec * 1000L) return false
            lastProbeAt[branchId] = now
            return true
        }
    }

    /** null 表示探测 API 失败，不能据此判定节点不可用，避免核心/网络异常时反复刷新订阅。 */
    private suspend fun probeAvailability(
        target: BranchRefreshTarget,
        snapshot: BranchSnapshot
    ): Boolean? {
        val sides = buildList {
            if (snapshot.primary.isNotEmpty()) add(target.primaryGroup)
            if (snapshot.fallback.isNotEmpty()) add(target.fallbackGroup)
        }
        if (sides.isEmpty()) return false
        var anyUsable = false
        var anyFailure = false
        for (group in sides) {
            val result = api.groupDelay(group)
            if (result.isFailure) {
                anyFailure = true
                continue
            }
            val delays = result.getOrNull().orEmpty().values
            val usable = delays.any { delay ->
                delay > 0 && (target.maxDelayMs <= 0 || delay <= target.maxDelayMs)
            }
            if (usable) anyUsable = true
        }
        if (anyUsable) return true
        return if (anyFailure) null else false
    }

    private suspend fun refreshRepositoryBranch(target: BranchRefreshTarget) {
        when (target.kind) {
            BranchKind.DEVICE -> devicePolicies.refreshBranchSnapshot(target.policyId)
            BranchKind.DOMAIN -> domainPolicies.refreshBranchSnapshot(target.policyId)
        }
    }

    private suspend fun refreshBranch(
        target: BranchRefreshTarget,
        staleSnapshot: BranchSnapshot,
        now: Long
    ): Boolean {
        if (now - lastCycleAt < BranchRefreshPolicy.GLOBAL_CYCLE_GAP_MS) return false
        if (!cycleMutex.tryLock()) return false
        try {
            val actualNow = clock()
            if (actualNow - lastCycleAt < BranchRefreshPolicy.GLOBAL_CYCLE_GAP_MS) return false
            val snapshot = branchStore.get(target.branchId) ?: staleSnapshot
            if (actualNow < snapshot.cooldownUntil) return false
            if (!networkLikelyUp()) {
                branchStore.update(target.branchId) {
                    it.copy(lastError = "外网或默认路由不可用，暂不刷新订阅")
                }
                return false
            }

            val current = settings.settings.first()
            val allProfiles = SubscriptionCodec.decode(current.subscriptions)
            val sourceIds = snapshot.nodes.map { it.subscriptionId }.filter { it.isNotBlank() }.toSet()
            val candidates = if (sourceIds.isEmpty()) allProfiles else allProfiles.filter { it.id in sourceIds }
            if (candidates.isEmpty()) {
                enterCooldown(target.branchId, snapshot, actualNow, "没有可刷新的订阅来源")
                lastCycleAt = actualNow
                return true
            }

            var fetchedAny = false
            var templateFetched = false
            for (profile in candidates) {
                val result = profiles.fetchToCache(profile)
                if (result.isSuccess) {
                    fetchedAny = true
                    if (profile.id == current.templateId) templateFetched = true
                }
            }
            if (fetchedAny) refreshRepositoryBranch(target)

            val applied = if (templateFetched) {
                val template = allProfiles.firstOrNull { it.id == current.templateId }
                if (template != null) profiles.installFromCache(template)
                else configCoordinator.apply("枝干节点刷新")
            } else {
                configCoordinator.apply("枝干节点刷新")
            }
            val availableAfter = if (applied.isSuccess) {
                branchStore.get(target.branchId)?.let { probeAvailability(target, it) }
            } else {
                null
            }
            lastCycleAt = clock()
            if (availableAfter == true) {
                branchStore.update(target.branchId) {
                    it.copy(
                        lastRefreshAt = actualNow,
                        cooldownUntil = 0L,
                        consecutiveFailures = 0,
                        refreshAttempts = 0,
                        lastError = ""
                    )
                }
            } else {
                enterCooldown(target.branchId, snapshot, actualNow, "刷新后仍无可用节点")
            }
            return true
        } finally {
            cycleMutex.unlock()
        }
    }

    /** 直接做一次直连 204 探测，不依赖系统是否提供 ping/curl，也不受 ICMP 被禁影响。 */
    private suspend fun networkLikelyUp(): Boolean = withContext(Dispatchers.IO) {
        val endpoints = listOf(
            "http://connectivitycheck.gstatic.com/generate_204",
            "https://cp.cloudflare.com/generate_204"
        )
        endpoints.any { endpoint ->
            runCatching {
                val connection = (java.net.URL(endpoint).openConnection() as java.net.HttpURLConnection).apply {
                    connectTimeout = 3_000
                    readTimeout = 3_000
                    requestMethod = "GET"
                    useCaches = false
                    instanceFollowRedirects = false
                }
                try {
                    connection.responseCode in 200..399
                } finally {
                    connection.disconnect()
                }
            }.getOrDefault(false)
        }
    }

    private fun enterCooldown(branchId: String, snapshot: BranchSnapshot, now: Long, reason: String) {
        val attempts = snapshot.refreshAttempts + 1
        val cooldown = BranchRefreshPolicy.backoffMs(attempts)
        branchStore.update(branchId) {
            it.copy(
                lastRefreshAt = now,
                cooldownUntil = now + cooldown,
                consecutiveFailures = 0,
                refreshAttempts = attempts,
                lastError = "$reason，${cooldown / 60_000} 分钟后重试"
            )
        }
    }
}
