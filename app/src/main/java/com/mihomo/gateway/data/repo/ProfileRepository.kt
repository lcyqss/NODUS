package com.mihomo.gateway.data.repo

import com.mihomo.gateway.core.AppConfig
import android.content.Context
import android.util.Log
import com.mihomo.gateway.core.CoreInstaller
import com.mihomo.gateway.core.ShellExecutor
import com.mihomo.gateway.data.api.MihomoApi
import com.mihomo.gateway.data.catalog.NodeCatalogRepository
import com.mihomo.gateway.data.catalog.NodePool
import com.mihomo.gateway.data.catalog.NodePoolParser
import com.mihomo.gateway.data.catalog.PoolProxyDefinition
import com.mihomo.gateway.data.catalog.ProviderCacheCodec
import com.mihomo.gateway.data.catalog.ProviderCacheEntry
import com.mihomo.gateway.data.catalog.ProviderSource
import com.mihomo.gateway.data.config.ConfigCompiler
import com.mihomo.gateway.data.config.ConfigDocument
import com.mihomo.gateway.data.config.ConfigTransaction
import com.mihomo.gateway.data.config.ManagedSections
import com.mihomo.gateway.data.store.BranchSnapshotStore
import com.mihomo.gateway.data.store.RuleSnapshotStore
import com.mihomo.gateway.data.policy.DevicePolicyApplier
import com.mihomo.gateway.data.policy.DomainPolicyApplier
import com.mihomo.gateway.data.policy.PolicyRuleCompiler
import com.mihomo.gateway.data.policy.toPolicyRule
import com.mihomo.gateway.data.store.SettingsStore
import com.mihomo.gateway.model.ProviderMeta
import com.mihomo.gateway.model.SubscriptionCodec
import com.mihomo.gateway.model.SubscriptionFailover
import com.mihomo.gateway.model.SubscriptionProfile
import com.mihomo.gateway.model.SubscriptionRetryPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.yaml.snakeyaml.Yaml
import org.yaml.snakeyaml.constructor.SafeConstructor
import java.io.File
import java.util.concurrent.TimeUnit

data class ProfileFetch(
    val nodeCount: Int,
    val providers: List<ProviderMeta>,
    /** 远程 Provider 侧车下载/解析错误，空表示正常。 */
    val providerError: String = ""
)

interface ProfileRepository {
    /** 下载并写入该订阅的缓存，返回解析出的节点数与 provider 元数据。 */
    suspend fun fetchToCache(profile: SubscriptionProfile): Result<ProfileFetch>

    /** 用该订阅的缓存配置热重载内核，并把它设为当前订阅。 */
    suspend fun installFromCache(profile: SubscriptionProfile): Result<Unit>

    /** 优先用缓存切换；缓存缺失或按间隔已过期时先下载。 */
    suspend fun switchTo(profile: SubscriptionProfile): Result<Unit>

    /** 按各自间隔更新所有订阅：非当前订阅只更新缓存，当前订阅额外热重载。 */
    suspend fun autoUpdateDue(): Result<Int>

    /** 读取缓存里的 provider 元数据（只读）。 */
    suspend fun readProviders(profile: SubscriptionProfile): List<ProviderMeta>

    /** 远程 Provider 侧车缓存中的节点总数（未下载/无远程 Provider 为 0）。 */
    suspend fun providerCacheNodeCount(profile: SubscriptionProfile): Int = 0

    /** 读取 Provider 级侧车状态（节点数、更新时间、间隔、错误）。 */
    suspend fun providerCacheEntries(profile: SubscriptionProfile): List<ProviderCacheEntry> = emptyList()

    /** 清理已不在订阅列表中的孤儿缓存文件，返回删除数量。 */
    suspend fun pruneOrphanCaches(): Int = 0

    /** 返回当前缺少本地缓存文件的订阅列表（备份恢复后检测）。 */
    suspend fun missingCacheProfiles(): List<SubscriptionProfile> = emptyList()

    /** 重新下载所有缺少缓存的订阅，返回成功下载数量。 */
    suspend fun redownloadMissingCaches(): Result<Int> = Result.success(0)

    /** 按 Provider 自身 interval 刷新到期远程 Provider 缓存，返回刷新的订阅/Provider 数量。 */
    suspend fun refreshDueProviders(): Result<Int> = Result.success(0)

    /** 手动立即刷新指定订阅的全部远程 Provider 缓存，返回本次 Provider 错误提示（空表示正常）。 */
    suspend fun refreshProvidersNow(profile: SubscriptionProfile): Result<String> = Result.success("")

    /** 手动立即刷新指定订阅中的单个 Provider，返回本次该 Provider 的错误提示（空表示正常）。 */
    suspend fun refreshProviderNow(profile: SubscriptionProfile, providerName: String): Result<String> = Result.success("")

    suspend fun deleteCache(profile: SubscriptionProfile)

    suspend fun reload(): Result<Unit>
    suspend fun installCore(force: Boolean = false): Result<String>
}

class ProfileRepositoryImpl(
    private val context: Context,
    private val shell: ShellExecutor,
    private val api: MihomoApi,
    private val settings: SettingsStore,
    private val coreInstaller: CoreInstaller,
    private val rules: RuleRepository,
    private val devicePolicies: DevicePolicyApplier,
    private val domainPolicies: DomainPolicyApplier,
    private val configTransaction: ConfigTransaction,
    private val snapshot: RuleSnapshotStore,
    private val domainSnapshot: RuleSnapshotStore,
    private val nodeCatalog: NodeCatalogRepository,
    private val branchSnapshots: BranchSnapshotStore,
    private val base: String = AppConfig.BASE_DIR
) : ProfileRepository {

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    /** 串行化配置写入：手动切换与后台自动更新可能同时触发。 */
    private val installMutex = Mutex()

    private val fetchLocks = Array(16) { Mutex() }

    override suspend fun fetchToCache(profile: SubscriptionProfile): Result<ProfileFetch> =
        withContext(Dispatchers.IO) {
            val lock = fetchLocks[Math.floorMod(profile.id.hashCode(), fetchLocks.size)]
            lock.withLock { fetchToCacheLocked(profile) }
        }

    private suspend fun fetchToCacheLocked(profile: SubscriptionProfile): Result<ProfileFetch> {
        val url = profile.url.trim()
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            return Result.failure(IllegalArgumentException("请输入 http(s) 订阅链接"))
        }
        val body = download(url).getOrElse { error ->
            val now = System.currentTimeMillis()
            updateProfileMeta(profile.id) {
                it.copy(
                    lastAttemptAt = now,
                    updateFailures = it.updateFailures + 1,
                    lastError = error.message?.take(120)?.ifBlank { "下载失败" } ?: "下载失败"
                )
            }
            return Result.failure(error)
        }
        val meta = runCatching { parseMeta(body) }.getOrElse { ProfileFetch(0, emptyList()) }
        val cache = cacheFile(profile)
        val writeResult = runCatching {
            cache.parentFile?.mkdirs()
            val tmp = File(cache.parentFile, "${cache.name}.tmp")
            tmp.writeText(body)
            if (cache.exists()) cache.delete()
            if (!tmp.renameTo(cache)) {
                tmp.copyTo(cache, overwrite = true)
                tmp.delete()
            }
        }
        if (writeResult.isFailure) {
            val error = writeResult.exceptionOrNull() ?: IllegalStateException("写入缓存失败")
            val now = System.currentTimeMillis()
            updateProfileMeta(profile.id) {
                it.copy(
                    lastAttemptAt = now,
                    updateFailures = it.updateFailures + 1,
                    lastError = error.message?.take(120)?.ifBlank { "写入缓存失败" } ?: "写入缓存失败"
                )
            }
            return Result.failure(error)
        }
        val now = System.currentTimeMillis()
        updateProfileMeta(profile.id) {
            it.copy(
                lastUpdateAt = now,
                lastAttemptAt = now,
                updateFailures = 0,
                nodeCount = meta.nodeCount,
                lastError = ""
            )
        }
        val providerError = refreshProviderCache(profile, body) ?: ""
        return Result.success(meta.copy(providerError = providerError))
    }

    override suspend fun installFromCache(profile: SubscriptionProfile): Result<Unit> =
        withContext(Dispatchers.IO) {
            val cache = cacheFile(profile)
            if (!cache.exists()) {
                val error = IllegalStateException("没有可用的缓存配置，请先更新")
                updateProfileMeta(profile.id) { it.copy(lastError = error.message.orEmpty()) }
                return@withContext Result.failure(error)
            }
            install(cache, profile)
                .onSuccess {
                    updateProfileMeta(profile.id) { if (it.lastError.isBlank()) it else it.copy(lastError = "") }
                }
                .onFailure { error ->
                    updateProfileMeta(profile.id) {
                        it.copy(
                            lastError = error.message?.take(120)?.ifBlank { "应用订阅失败" }
                                ?: "应用订阅失败"
                        )
                    }
                }
        }

    override suspend fun switchTo(profile: SubscriptionProfile): Result<Unit> =
        withContext(Dispatchers.IO) {
            val cache = cacheFile(profile)
            val stale = profile.autoUpdateMinutes > 0 &&
                System.currentTimeMillis() - profile.lastUpdateAt >
                profile.autoUpdateMinutes * 60_000L
            if (cache.exists() && !stale) {
                installFromCache(profile).onSuccess { return@withContext Result.success(Unit) }
            }
            fetchToCache(profile).getOrElse { return@withContext Result.failure(it) }
            installFromCache(profile)
        }

    override suspend fun autoUpdateDue(): Result<Int> = withContext(Dispatchers.IO) {
        val current = settings.settings.first()
        val list = SubscriptionCodec.decode(current.subscriptions)
        var updated = 0
        var lastError: Throwable? = null
        var activeFailed = false
        val now = System.currentTimeMillis()
        for (profile in list) {
            if (profile.autoUpdateMinutes <= 0) continue
            if (!SubscriptionRetryPolicy.isDue(profile, now)) continue
            val fetched = fetchToCache(profile)
            if (fetched.isFailure) {
                lastError = fetched.exceptionOrNull()
                if (profile.id == current.templateId) activeFailed = true
                continue
            }
            updated++
            if (profile.id == current.templateId) {
                installFromCache(profile).onFailure { error ->
                    lastError = error
                    activeFailed = true
                    updateProfileMeta(profile.id) {
                        it.copy(lastError = error.message?.take(120) ?: "应用订阅失败")
                    }
                }
            }
        }
        val recovered = activeFailed && failoverAfterUpdateFailure()
        if (updated == 0 && lastError != null && !recovered) {
            Result.failure(lastError ?: IllegalStateException("自动更新失败"))
        } else {
            Result.success(updated)
        }
    }

    /** 当前订阅后台更新失败后，按显式开关与默认备用设置切换一次，原订阅保留为备用便于回滚。 */
    private suspend fun failoverAfterUpdateFailure(): Boolean {
        val snapshot = settings.settings.first()
        val activeId = snapshot.templateId
        val failed = SubscriptionCodec.decode(snapshot.subscriptions)
            .firstOrNull { it.id == activeId }
        val target = SubscriptionFailover.select(snapshot, activeId) ?: return false
        return switchTo(target).fold(
            onSuccess = {
                settings.update {
                    it.copy(
                        activeSubId = target.id,
                        templateSubId = target.id,
                        subName = target.name,
                        fallbackSubId = activeId
                    )
                }
                Log.i(TAG, "auto failover: ${failed?.name.orEmpty()} -> ${target.name}")
                true
            },
            onFailure = { error ->
                Log.w(TAG, "auto failover to ${target.name} failed: ${error.message}")
                false
            }
        )
    }

    override suspend fun readProviders(profile: SubscriptionProfile): List<ProviderMeta> =
        withContext(Dispatchers.IO) {
            val cache = cacheFile(profile)
            if (!cache.exists()) return@withContext emptyList()
            runCatching { parseMeta(cache.readText()).providers }.getOrDefault(emptyList())
        }

    override suspend fun providerCacheNodeCount(profile: SubscriptionProfile): Int =
        withContext(Dispatchers.IO) {
            val sidecar = NodePool.providerSidecarFile(context.filesDir, profile.id)
            if (!sidecar.exists()) return@withContext 0
            runCatching { ProviderCacheCodec.decodeNodeCount(sidecar.readText()) }.getOrDefault(0)
        }

    override suspend fun providerCacheEntries(profile: SubscriptionProfile): List<ProviderCacheEntry> =
        withContext(Dispatchers.IO) {
            val sidecar = NodePool.providerSidecarFile(context.filesDir, profile.id)
            if (!sidecar.exists()) return@withContext emptyList()
            runCatching { ProviderCacheCodec.decodeEntries(sidecar.readText()) }.getOrDefault(emptyList())
        }

    override suspend fun pruneOrphanCaches(): Int = withContext(Dispatchers.IO) {
        val current = settings.settings.first()
        val validNames = SubscriptionCodec.decode(current.subscriptions)
            .flatMap { NodePool.cacheFileNames(it.id) }
            .toSet()
        val dir = File(context.filesDir, "profiles")
        if (!dir.exists()) return@withContext 0
        var deleted = 0
        dir.listFiles()?.forEach { file ->
            if (!file.isFile) return@forEach
            val name = file.name
            val managed = name.endsWith(".yaml") || name.endsWith(".providers.json")
            if (managed && name !in validNames && file.delete()) deleted++
        }
        deleted
    }

    override suspend fun missingCacheProfiles(): List<SubscriptionProfile> =
        withContext(Dispatchers.IO) {
            val current = settings.settings.first()
            SubscriptionCodec.decode(current.subscriptions)
                .filter { !cacheFile(it).exists() }
        }

    override suspend fun redownloadMissingCaches(): Result<Int> = withContext(Dispatchers.IO) {
        try {
            var restored = 0
            for (profile in missingCacheProfiles()) {
                if (fetchToCache(profile).isSuccess) restored++
            }
            Result.success(restored)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun deleteCache(profile: SubscriptionProfile) {
        withContext(Dispatchers.IO) {
            cacheFile(profile).delete()
            NodePool.providerSidecarFile(context.filesDir, profile.id).delete()
        }
    }

    /**
     * 远程 proxy-providers 不能直接从订阅原文拿到节点列表，
     * 在订阅更新时顺带下载 Provider 节点并写入侧车缓存，供节点池和多订阅策略使用。
     * 下载失败时保留旧侧车，避免临时网络问题清空已有节点。
     */
    override suspend fun refreshDueProviders(): Result<Int> = withContext(Dispatchers.IO) {
        try {
            val current = settings.settings.first()
            val profiles = SubscriptionCodec.decode(current.subscriptions)
            val now = System.currentTimeMillis()
            var changed = 0
            for (profile in profiles) {
                val cache = cacheFile(profile)
                if (!cache.exists()) continue
                val body = runCatching { cache.readText() }.getOrNull() ?: continue
                val sources = runCatching { NodePoolParser.providerSources(body) }.getOrDefault(emptyList())
                if (sources.isEmpty()) continue
                val sidecar = NodePool.providerSidecarFile(context.filesDir, profile.id)
                val existing = if (sidecar.exists()) {
                    runCatching { ProviderCacheCodec.decodeEntries(sidecar.readText()) }.getOrDefault(emptyList())
                } else {
                    emptyList()
                }
                val dueKeys = sources.filter { source ->
                    val old = existing.firstOrNull { it.key == source.key }
                        ?: existing.firstOrNull { source.name.isNotBlank() && it.name == source.name }
                    val intervalSeconds = source.intervalSec.takeIf { it > 0 } ?: DEFAULT_PROVIDER_INTERVAL_SEC
                    old == null || now - old.updatedAt >= intervalSeconds * 1000L
                }.map { it.key }.toSet()
                if (dueKeys.isEmpty()) continue
                if (refreshProviderCache(profile, body, dueKeys) != null) changed++
            }
            Result.success(changed)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun refreshProvidersNow(profile: SubscriptionProfile): Result<String> =
        withContext(Dispatchers.IO) {
            try {
                val cache = cacheFile(profile)
                if (!cache.exists()) {
                    return@withContext Result.failure(IllegalStateException("没有缓存配置，请先更新订阅"))
                }
                val body = runCatching { cache.readText() }.getOrElse { return@withContext Result.failure(it) }
                Result.success(refreshProviderCache(profile, body, onlyKeys = null) ?: "")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    override suspend fun refreshProviderNow(
        profile: SubscriptionProfile,
        providerName: String
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val cache = cacheFile(profile)
            if (!cache.exists()) {
                return@withContext Result.failure(IllegalStateException("没有缓存配置，请先更新订阅"))
            }
            val body = runCatching { cache.readText() }.getOrElse { return@withContext Result.failure(it) }
            val source = NodePoolParser.providerSources(body)
                .firstOrNull { it.name == providerName }
                ?: return@withContext Result.failure(IllegalStateException("未找到 Provider：$providerName"))
            val message = refreshProviderCache(profile, body, onlyKeys = setOf(source.key)) ?: ""
            Result.success(message)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private suspend fun refreshProviderCache(
        profile: SubscriptionProfile,
        body: String,
        onlyKeys: Set<String>? = null
    ): String? {
        val sidecar = NodePool.providerSidecarFile(context.filesDir, profile.id)
        val sources = runCatching { NodePoolParser.providerSources(body) }.getOrDefault(emptyList())
        if (sources.isEmpty()) {
            if (onlyKeys != null) return null
            sidecar.delete()
            updateProviderError(profile.id, "")
            return ""
        }
        val targetSources = if (onlyKeys == null) sources else sources.filter { it.key in onlyKeys }
        if (targetSources.isEmpty()) return null
        val existing = if (sidecar.exists()) {
            runCatching { ProviderCacheCodec.decodeEntries(sidecar.readText()) }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
        val nextEntries = LinkedHashMap<String, ProviderCacheEntry>()
        if (onlyKeys != null) {
            // 只刷新到期 Provider 时保留其余 Provider 的现有缓存
            for (source in sources) {
                if (source.key in onlyKeys) continue
                val old = existing.firstOrNull { it.key == source.key }
                    ?: existing.firstOrNull { source.name.isNotBlank() && it.name == source.name }
                    ?: continue
                nextEntries[source.key] = old.copy(
                    key = source.key,
                    name = source.name,
                    intervalSec = source.intervalSec
                )
            }
        }
        val errors = mutableListOf<String>()
        var anySuccess = false
        val now = System.currentTimeMillis()
        val semaphore = Semaphore(4)
        val fetched = coroutineScope {
            targetSources.map { source ->
                val old = existing.firstOrNull { it.key == source.key }
                    ?: existing.firstOrNull { source.name.isNotBlank() && it.name == source.name }
                async {
                    val result = semaphore.withPermit { fetchProvider(source, old) }
                    Triple(source, old, result)
                }
            }.awaitAll()
        }
        for ((source, old, result) in fetched) {
            val oldEntry = old?.copy(key = source.key, name = source.name, intervalSec = source.intervalSec)
            when (result) {
                is ProviderFetchResult.Updated -> {
                    val parsed = NodePoolParser.parseProvider(result.body)
                    if (parsed.isNotEmpty()) {
                        nextEntries[source.key] = ProviderCacheEntry(
                            key = source.key,
                            name = source.name,
                            urlHash = NodePool.shortHash(source.url, 6),
                            updatedAt = now,
                            definitions = parsed,
                            etag = result.etag,
                            lastModified = result.lastModified,
                            intervalSec = source.intervalSec,
                            lastError = ""
                        )
                        anySuccess = true
                    } else {
                        val error = "Provider 未返回可用节点"
                        errors += "${source.name}: $error"
                        nextEntries[source.key] = (oldEntry ?: ProviderCacheEntry(
                            key = source.key,
                            name = source.name,
                            urlHash = NodePool.shortHash(source.url, 6),
                            intervalSec = source.intervalSec
                        )).copy(updatedAt = now, lastError = error)
                    }
                }
                ProviderFetchResult.NotModified -> {
                    if (oldEntry != null && oldEntry.definitions.isNotEmpty()) {
                        nextEntries[source.key] = oldEntry.copy(updatedAt = now, lastError = "")
                        anySuccess = true
                    } else {
                        errors += "${source.name}: Provider 304 但本地无缓存"
                    }
                }
                is ProviderFetchResult.Failed -> {
                    errors += "${source.name}: ${result.message}"
                    nextEntries[source.key] = (oldEntry ?: ProviderCacheEntry(
                        key = source.key,
                        name = source.name,
                        urlHash = NodePool.shortHash(source.url, 6),
                        intervalSec = source.intervalSec
                    )).copy(updatedAt = now, lastError = result.message.take(120))
                    Log.w(TAG, "provider download failed for ${profile.id.take(8)}/${source.name}: ${result.message}")
                }
            }
        }
        val writeFailed = runCatching {
            sidecar.parentFile?.mkdirs()
            val tmp = File(sidecar.parentFile, "${sidecar.name}.tmp")
            tmp.writeText(ProviderCacheCodec.encodeEntries(nextEntries.values.toList()))
            if (sidecar.exists()) sidecar.delete()
            if (!tmp.renameTo(sidecar)) {
                tmp.copyTo(sidecar, overwrite = true)
                tmp.delete()
            }
        }.onFailure { Log.w(TAG, "provider cache write failed: ${it.message}") }.isFailure
        val aggregateError = nextEntries.values.firstNotNullOfOrNull { entry ->
            entry.lastError.takeIf { it.isNotBlank() }?.let { "${entry.name.ifBlank { entry.key }}: $it" }
        }
        val message = when {
            writeFailed -> "Provider 缓存写入失败"
            errors.isNotEmpty() && anySuccess -> ("部分 Provider 更新失败: " + errors.first()).take(120)
            errors.isNotEmpty() -> ("Provider 更新失败: " + errors.first()).take(120)
            aggregateError != null -> ("部分 Provider 更新失败: $aggregateError").take(120)
            else -> ""
        }
        updateProviderError(profile.id, message)
        return message
    }

    private sealed interface ProviderFetchResult {
        data class Updated(val body: String, val etag: String, val lastModified: String) : ProviderFetchResult
        data object NotModified : ProviderFetchResult
        data class Failed(val message: String) : ProviderFetchResult
    }

    private suspend fun fetchProvider(
        source: ProviderSource,
        old: ProviderCacheEntry?
    ): ProviderFetchResult = withContext(Dispatchers.IO) {
        try {
            val builder = Request.Builder()
                .url(source.url)
                .header("User-Agent", "clash.meta")
                .header("Accept", "*/*")
            if (!old?.etag.isNullOrBlank()) builder.header("If-None-Match", old!!.etag)
            if (!old?.lastModified.isNullOrBlank()) builder.header("If-Modified-Since", old!!.lastModified)
            client.newCall(builder.build()).execute().use { response ->
                when {
                    response.code == 304 -> ProviderFetchResult.NotModified
                    response.isSuccessful -> {
                        val body = response.body?.string().orEmpty()
                        if (body.isBlank()) ProviderFetchResult.Failed("Provider 内容为空")
                        else ProviderFetchResult.Updated(
                            body,
                            response.header("ETag").orEmpty(),
                            response.header("Last-Modified").orEmpty()
                        )
                    }
                    else -> ProviderFetchResult.Failed("Provider 下载失败: HTTP ${response.code}")
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ProviderFetchResult.Failed(
                e.message?.take(80)?.ifBlank { "Provider 下载失败" } ?: "Provider 下载失败"
            )
        }
    }

    private suspend fun updateProviderError(subscriptionId: String, message: String) {
        updateProfileMeta(subscriptionId) { profile ->
            if (profile.providerError == message) profile else profile.copy(providerError = message)
        }
    }

    override suspend fun reload(): Result<Unit> = withContext(Dispatchers.IO) {
        val result = shell.run("sh $base/set-ipver.sh ${currentIpModeArg()}", 60_000)
        if (result.code == 0) {
            if (coreRunning()) waitReady()
            Result.success(Unit)
        } else {
            Result.failure(IllegalStateException(result.stdout.take(300)))
        }
    }

    override suspend fun installCore(force: Boolean): Result<String> = coreInstaller.ensure(force)

    // ---------- 内部 ----------

    private suspend fun download(url: String): Result<String> {
        return try {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", "clash.meta")
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return Result.failure(IllegalStateException("下载失败: HTTP ${response.code}"))
                }
                val body = response.body?.string().orEmpty()
                if (body.isBlank()) return Result.failure(IllegalStateException("订阅内容为空"))
                if (!body.contains("proxies:") && !body.contains("proxy-providers:")) {
                    return Result.failure(IllegalStateException("不是 Clash 配置"))
                }
                Result.success(body)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "download failed: ${e.message}")
            Result.failure(e)
        }
    }

    private fun cacheFile(profile: SubscriptionProfile): File =
        File(File(context.filesDir, "profiles"), "${SubscriptionCodec.cacheId(profile.id)}.yaml")

    private fun parseMeta(body: String): ProfileFetch {
        val root = Yaml(SafeConstructor()).load<Any?>(body) as? Map<*, *>
            ?: return ProfileFetch(0, emptyList())
        val nodeCount = (root["proxies"] as? List<*>)?.size ?: 0
        val providers = (root["proxy-providers"] as? Map<*, *>)?.entries?.mapNotNull { entry ->
            val value = entry.value as? Map<*, *> ?: return@mapNotNull null
            val payload = value["payload"] as? List<*>
            ProviderMeta(
                name = entry.key?.toString().orEmpty(),
                type = value["type"]?.toString().orEmpty().ifBlank { "http" },
                url = value["url"]?.toString().orEmpty(),
                nodeCount = payload?.size ?: -1
            )
        } ?: emptyList()
        return ProfileFetch(nodeCount, providers)
    }

    private suspend fun updateProfileMeta(
        id: String,
        block: (SubscriptionProfile) -> SubscriptionProfile
    ) {
        settings.update { current ->
            val list = SubscriptionCodec.decode(current.subscriptions)
                .map { if (it.id == id) block(it) else it }
            current.copy(subscriptions = SubscriptionCodec.encode(list))
        }
    }

    private suspend fun setActive(id: String) {
        settings.update { current ->
            val list = SubscriptionCodec.decode(current.subscriptions)
            val name = list.firstOrNull { it.id == id }?.name ?: current.subName
            current.copy(activeSubId = id, templateSubId = id, subName = name)
        }
    }

    private suspend fun restoreActive(id: String, name: String) {
        settings.update { it.copy(activeSubId = id, templateSubId = id, subName = name) }
    }

    /** 原子替换：先备份，切换订阅配置并保留用户选择的地址族和运行模式；不可用则回滚。 */
    private suspend fun install(file: File, profile: SubscriptionProfile): Result<Unit> = installMutex.withLock {
        val previousSettings = settings.settings.first()
        val switched = previousSettings.templateId != profile.id
        // 先切到目标订阅，策略编译时 NodeCatalog 才能读取新订阅的节点
        if (switched) setActive(profile.id)
        suspend fun abort(message: String): Result<Unit> {
            if (switched) restoreActive(previousSettings.templateId, previousSettings.subName)
            return Result.failure(IllegalStateException(message))
        }

        val backup = "$base/config.yaml.bak.auto"
        val running = coreRunning()
        val modeArg = currentIpModeArg()
        // 订阅配置会整体覆盖 config.yaml，先记下当前运行模式，写完再恢复
        val runtimeMode = currentRuntimeMode()

        val prepare = shell.run("cp -f $base/config.yaml $backup", 20_000)
        if (prepare.code != 0) {
            return@withLock abort("备份配置失败")
        }

        val quotedFile = "'${file.absolutePath.replace("'", "'\\''")}'"
        val replace = shell.run(
            "cp -f $quotedFile $base/config.yaml && " +
                "sh $base/ensure_config.sh && sh $base/set-ipver.sh $modeArg",
            90_000
        )
        if (replace.code != 0) {
            rollback(backup, modeArg, running)
            return@withLock abort("应用配置失败: ${replace.stdout.take(200)}")
        }
        writeRuntimeMode(runtimeMode)

        // 内核运行中才需要等 API 就绪；停止状态下只落盘，等下次启动生效
        if (running && !waitReady()) {
            rollback(backup, modeArg, running)
            return@withLock abort("新配置无法启动，已回滚")
        }

        // 自定义规则 / 设备策略 / 域名策略统一编译进配置
        // 此时 config.yaml 是全新的订阅原文，不含旧受管块，因此不传旧快照做剥离，
        // 避免订阅里恰好与旧自定义规则相同的规则被误删。
        val baseText = shell.run("cat $base/config.yaml 2>/dev/null", 20_000).stdout
        val ruleLines = PolicyRuleCompiler.lines(rules.rules.value.map { it.toPolicyRule() })
        var compiledDomainRules: List<String> = emptyList()
        var injectedNames: Set<String> = emptySet()
        val compiled = try {
            if (baseText.isNotBlank()) {
                val baseWithRules = ConfigDocument.withCustomRules(
                    baseText,
                    emptyList(),
                    ruleLines,
                    emptyList()
                )
                val device = devicePolicies.renderContribution(baseWithRules)
                val domain = domainPolicies.renderContribution()
                if (device.isSuccess && domain.isSuccess) {
                    val domainContribution = domain.getOrThrow()
                    compiledDomainRules = domainContribution.rules
                    val sections = ManagedSections(
                        customRuleLines = ruleLines,
                        deviceGroups = device.getOrThrow().groups,
                        deviceSubRules = device.getOrThrow().subRules,
                        deviceListeners = device.getOrThrow().listeners,
                        domainGroups = domainContribution.groups,
                        domainRules = domainContribution.rules
                    )
                    val originalNames = ConfigDocument.proxyNames(baseText)
                    val pool = nodeCatalog.snapshot()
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
                    injectedNames = extraProxies.mapNotNull { it["name"]?.toString() }.toSet()
                    ConfigCompiler.compile(
                        baseText,
                        sections,
                        extraProxies = extraProxies,
                        poolAliasNames = poolAliases
                    ) to device.getOrThrow()
                } else {
                    null
                }
            } else null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            rollback(backup, modeArg, running)
            return@withLock abort("配置解析失败，已回滚: ${e.message}")
        }

        if (compiled == null) {
            rollback(backup, modeArg, running)
            return@withLock abort("策略编译失败，已回滚")
        }

        val applied = configTransaction.mutate(
            reason = "订阅配置",
            reload = false
        ) { original ->
            if (original.trimEnd() != baseText.trimEnd()) {
                throw IllegalStateException("配置已被其他操作修改，请重试")
            }
            compiled.first to Unit
        }
        if (applied.isFailure) {
            rollback(backup, modeArg, running)
            return@withLock abort("配置编译失败，已回滚: ${applied.exceptionOrNull()?.message}")
        }

        // 两处注入都只改文件：运行中统一热重载一次，失败回滚
        if (running) {
            val reload = api.reloadConfigs()
            if (reload.isFailure) {
                rollback(backup, modeArg, running)
                return@withLock abort("配置重载失败，已回滚: ${reload.exceptionOrNull()?.message}")
            }
        }

        // 新配置已生效：先写规则文件/防火墙副作用，失败则回滚整次订阅切换
        devicePolicies.writeSideEffects(compiled.second).onFailure { error ->
            rollback(backup, modeArg, running, restoreSideEffects = true)
            return@withLock abort("策略规则应用失败，已回滚: ${error.message}")
        }
        // 副作用成功后同步快照/已应用状态
        val ruleSnapshot = snapshot.write(ruleLines)
        val domainRuleSnapshot = domainSnapshot.write(compiledDomainRules)
        runCatching { devicePolicies.markApplied() }
        rules.markApplied()
        Log.i(TAG, "config compiled with ${ruleLines.size} rules")
        if (ruleSnapshot.isFailure || domainRuleSnapshot.isFailure) {
            return@withLock Result.failure(IllegalStateException("保存规则快照失败"))
        }
        branchSnapshots.recordInjectedProxyNames(injectedNames)
        Result.success(Unit)
    }

    /** 读取 config.yaml 的运行模式；缺失时按 mihomo 默认 rule 处理。 */
    private suspend fun currentRuntimeMode(): String {
        val text = shell.run("grep -m1 '^mode:' $base/config.yaml 2>/dev/null").stdout
        return when (text.substringAfter(':', "").trim().lowercase()) {
            "global", "direct" -> text.substringAfter(':', "").trim().lowercase()
            else -> "rule"
        }
    }

    /** 订阅配置整体覆盖后，把用户选择的运行模式写回去（reload/重启不回退）。 */
    private suspend fun writeRuntimeMode(mode: String) {
        shell.run("sed -i 's/^mode:.*/mode: $mode/' $base/config.yaml", 5_000)
        val hasMode = shell.run("grep -q '^mode:' $base/config.yaml", 5_000).code == 0
        if (!hasMode) {
            shell.run("sed -i '1i mode: $mode' $base/config.yaml", 5_000)
        }
    }

    private suspend fun rollback(
        backup: String,
        modeArg: String,
        wasRunning: Boolean,
        restoreSideEffects: Boolean = false
    ) {
        devicePolicies.invalidateAppliedState()
        shell.run("cp -f $backup $base/config.yaml && sh $base/set-ipver.sh $modeArg", 90_000)
        if (wasRunning) waitReady()
        if (restoreSideEffects) {
            // 新配置已写出一部分策略副作用：按回滚后的旧配置重新生成并下发
            val restoredBase = shell.run("cat $base/config.yaml 2>/dev/null", 20_000).stdout
            if (restoredBase.isNotBlank()) {
                devicePolicies.renderContribution(restoredBase)
                    .onSuccess { old ->
                        devicePolicies.writeSideEffects(old)
                            .onSuccess { runCatching { devicePolicies.markApplied() } }
                            .onFailure { Log.w(TAG, "restore policy side effects failed: ${it.message}") }
                    }
                    .onFailure { Log.w(TAG, "restore policy contribution failed: ${it.message}") }
            }
        }
    }

    /** 读取 gateway.conf 中生效的地址族，切换订阅时保持用户选择，不再强制 auto。 */
    private suspend fun currentIpModeArg(): String {
        val text = shell.run("cat $base/gateway.conf 2>/dev/null").stdout
        val value = text.lineSequence()
            .firstOrNull { it.startsWith("IP_MODE=") }
            ?.substringAfter('=')
            ?.trim()
            ?.lowercase()
        return when (value) {
            "v6", "v4", "dual", "v6-only", "v4-only" -> value
            else -> "auto"
        }
    }

    private suspend fun coreRunning(): Boolean =
        shell.run("pidof mihomo >/dev/null 2>&1 && echo yes || echo no").stdout.trim() == "yes"

    private suspend fun waitReady(): Boolean {
        repeat(20) {
            if (api.version().isSuccess) return true
            delay(250)
        }
        return false
    }

    companion object {
        private const val TAG = "GW-Repo"
        private const val DEFAULT_PROVIDER_INTERVAL_SEC = 3600
    }
}
