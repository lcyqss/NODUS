package com.mihomo.gateway.model

/**
 * 节点出站地址族。
 *
 * - AUTO：启动/网络变化时探测本机 IPv6，自动在「IPv6 优先 / IPv4 优先」之间切换（热重载）
 * - DUAL：不覆写节点 ip-version，由内核同时解析 A/AAAA 择优
 * - V6/V4：优先一种协议，另一种回落
 * - V6_ONLY/V4_ONLY：严格只解析一种协议（无该协议地址的节点不可用）
 */
enum class IpMode(val label: String, val wireArg: String) {
    AUTO("自动", "auto"),
    DUAL("双栈", "dual"),
    V6("IPv6 优先", "v6"),
    V4("IPv4 优先", "v4"),
    V6_ONLY("仅 IPv6", "v6-only"),
    V4_ONLY("仅 IPv4", "v4-only")
}

data class VersionInfo(val version: String, val meta: Boolean)

data class ConfigInfo(
    val port: Int,
    val socksPort: Int,
    val redirPort: Int,
    val mode: String,
    val logLevel: String
)

data class ProxyNode(
    val name: String,
    val type: String,
    val udp: Boolean = false,
    val delay: Int? = null,
    val alive: Boolean? = null,
    val isGroup: Boolean = false,
    val now: String? = null,
    val all: List<String> = emptyList(),
    /** 展示名称：内部池别名映射为「原节点名 · 来源订阅」。 */
    val displayName: String = name,
    /** 节点来源订阅名称；模板原始节点为空。 */
    val sourceSubscription: String = "",
    /** 节点池稳定身份（订阅 id + 原始节点名）；收藏等持久化状态以此为键，避免定义变化后丢失。 */
    val poolKey: String = ""
)

data class ConnectionInfo(
    val id: String,
    val host: String,
    val sourceIP: String,
    val sourcePort: String,
    val destinationIP: String,
    val network: String,
    val rule: String,
    val rulePayload: String,
    val chains: List<String>,
    val upload: Long,
    val download: Long,
    val start: Long,
    /** 由 App 轮询差分推断：距离最后一次有流量的秒数。 */
    val idleSeconds: Long = 0L,
    /** true 表示空闲（界面上灰色显示）。 */
    val inactive: Boolean = false,
    /** 推断的策略来源：普通设备 / 设备策略 / 设备直连 / 域名策略。 */
    val policySource: String = ""
)

data class RuleInfo(val type: String, val payload: String, val proxy: String)

data class LogEntry(val level: String, val payload: String, val time: Long)

data class Traffic(val up: Long, val down: Long)

data class NetIface(val name: String, val cidr: String)

data class ProviderInfo(
    val name: String,
    val type: String,
    val vehicleType: String,
    val nodeCount: Int,
    val updatedAt: String,
    val testUrl: String,
    /** 该 Provider 当前在运行内核中的节点名，用于准确归属模板 Provider 节点。 */
    val proxyNames: List<String> = emptyList()
)

data class GatewayConf(
    val mode: IpMode = IpMode.AUTO,
    val blockIpv6: Boolean = true,
    val ipv6Gateway: Boolean = false,
    val directPrivateLan: Boolean = false,
    val udpProxy: Boolean = false,
    val udpProxyAll: Boolean = false,
    val iface: String = ""
)

data class GatewayState(
    val running: Boolean = false,
    val mode: IpMode = IpMode.AUTO,
    val blockIpv6: Boolean = true,
    val ipv6Gateway: Boolean = false,
    val interfaces: List<NetIface> = emptyList(),
    val version: String = "",
    val error: String? = null
)

data class AppSettings(
    val subscriptionUrl: String = "",
    val ipMode: IpMode = IpMode.AUTO,
    /** 内核运行模式 rule/global/direct；持久化以支持内核未运行时恢复与备份。 */
    val runtimeMode: String = "rule",
    val blockIpv6: Boolean = true,
    val ipv6Gateway: Boolean = false,
    val directPrivateLan: Boolean = false,
    val udpProxy: Boolean = false,
    val udpProxyAll: Boolean = false,
    val autoCleanIdle: Boolean = false,
    val autoCleanThreshold: Int = 800,
    val geoAutoUpdate: Boolean = false,
    val geoUpdateIntervalDays: Int = 7,
    val lastGeoUpdateAt: Long = 0L,
    val geoLastCheckAt: Long = 0L,
    val geoLastResult: String = "",
    val geoLastError: String = "",
    val geoLastVersion: String = "",
    val autoStart: Boolean = true,
    val desiredRunning: Boolean = true,
    val lastHealthAt: Long = 0L,
    val appUpdateLastCheckAt: Long = 0L,
    val lastHealthOk: Boolean = false,
    /** 上次健康检查时是否存在可用的 Wi-Fi / 热点网关接口；false 表示仅蜂窝或热点关闭的未就绪状态。 */
    val lastHealthHasGateway: Boolean = true,
    val lastHealthDetail: String = "",
    val updateIntervalHours: Int = 0,
    val lastUpdateAt: Long = 0L,
    val todayDate: String = "",
    val todayUp: Long = 0L,
    val todayDown: Long = 0L,
    val subName: String = "",
    val nodeCount: Int = 0,
    val favoriteNodes: String = "",
    val subscriptions: String = "",
    val activeSubId: String = "",
    /** 提供规则、DNS、端口和基础策略组骨架的模板订阅；为空时兼容回退到 activeSubId。 */
    val templateSubId: String = "",
    /** 删除当前模板订阅时优先切换到的备用订阅 id；为空则按列表顺序回落。 */
    val fallbackSubId: String = "",
    /** 当前订阅更新失败时自动切换到默认备用订阅（显式开启，默认关闭）。 */
    val autoFailover: Boolean = false,
    val devicePolicies: String = "",
    val domainPolicies: String = "[]",
    val nodeTags: String = "",
    val policyIntervalSec: Int = 60,
    val ipFollowIntervalSec: Int = 60,
    val conditionTemplates: String = ""
) {
    /** 有效模板订阅 id；兼容旧数据和旧调用方。 */
    val templateId: String get() = templateSubId.ifBlank { activeSubId }
}

data class SubscriptionProfile(
    val id: String,
    val name: String,
    val url: String,
    val lastUpdateAt: Long = 0L,
    val nodeCount: Int = 0,
    val autoUpdateMinutes: Int = 0,
    val lastError: String = "",
    /** 远程 proxy-providers 侧车下载/解析错误；订阅本身成功时单独展示。 */
    val providerError: String = "",
    /** 是否作为节点池来源；模板订阅始终提供基础节点。 */
    val enabledAsNodeSource: Boolean = true,
    /** 最近一次尝试自动/手动更新的时间（失败也更新），用于退避调度。 */
    val lastAttemptAt: Long = 0L,
    /** 连续更新失败次数；成功后清零。 */
    val updateFailures: Int = 0
)

/** 解析订阅 YAML 得到的 provider 元数据（只读，不持久化）。 */
data class ProviderMeta(
    val name: String,
    val type: String,
    val url: String = "",
    val nodeCount: Int = -1,
    val updatedAt: Long = 0L,
    val intervalSec: Int = 0,
    val error: String = "",
    val cacheBytes: Long = 0L
)

data class SubscriptionContribution(
    val localNodes: Int = 0,
    val providerNodes: Int = 0,
    val referencedBranches: Int = 0
) {
    val totalNodes: Int get() = localNodes + providerNodes
}

/** 订阅自动更新退避策略：失败不按短循环反复重试，同时受用户配置的上限约束。 */
object SubscriptionRetryPolicy {

    private val BACKOFF_MS = longArrayOf(
        5 * 60_000L,
        15 * 60_000L,
        60 * 60_000L,
        3 * 60 * 60_000L
    )

    fun backoffMs(failures: Int): Long {
        val index = (failures - 1).coerceAtLeast(0).coerceAtMost(BACKOFF_MS.lastIndex)
        return BACKOFF_MS[index]
    }

    /** 下次允许自动更新的时间；未开启自动更新时返回 Long.MAX_VALUE。 */
    fun nextAttemptAt(profile: SubscriptionProfile): Long {
        val intervalMs = profile.autoUpdateMinutes * 60_000L
        if (intervalMs <= 0L) return Long.MAX_VALUE
        if (profile.updateFailures <= 0) return profile.lastUpdateAt + intervalMs
        val base = maxOf(profile.lastUpdateAt, profile.lastAttemptAt)
        val retryDelay = minOf(intervalMs, backoffMs(profile.updateFailures))
        return base + retryDelay
    }

    fun isDue(profile: SubscriptionProfile, now: Long): Boolean =
        profile.autoUpdateMinutes > 0 && now >= nextAttemptAt(profile)
}

/** 订阅节点数汇总：本地 proxies + 已知 Provider 节点数；任一未知时仅返回可确认的本地数。 */
object SubscriptionNodeCounts {

    fun total(
        localNodeCount: Int,
        providers: List<ProviderMeta>,
        extraProviderNodes: Int = 0
    ): Int? {
        val local = localNodeCount.coerceAtLeast(0)
        val extra = extraProviderNodes.coerceAtLeast(0)
        if (providers.isEmpty()) return (local + extra).takeIf { it > 0 }
        val known = providers.filter { it.nodeCount >= 0 }.sumOf { it.nodeCount }
        val providerTotal = if (providers.any { it.nodeCount < 0 }) {
            if (extra > 0) known + extra else null
        } else {
            known
        }
        if (providerTotal == null) return local.takeIf { it > 0 }
        return (local + providerTotal).takeIf { it > 0 }
    }
}

/** 自动故障切换目标解析：仅在显式开启且默认备用有效时返回，避免静默切走流量。 */
object SubscriptionFailover {

    fun select(settings: AppSettings, activeId: String): SubscriptionProfile? {
        if (!settings.autoFailover || settings.templateId != activeId) return null
        val fallbackId = settings.fallbackSubId
        if (fallbackId.isBlank() || fallbackId == activeId) return null
        return SubscriptionCodec.decode(settings.subscriptions)
            .firstOrNull { it.id == fallbackId }
            ?.takeIf { it.id != activeId }
    }
}

object SubscriptionCodec {
    private val SAFE_ID = Regex("^[A-Za-z0-9._-]{1,80}$")

    /** 订阅 id 会用作缓存文件名，危险字符一律映射为稳定 UUID，避免路径穿越/命令注入。 */
    fun cacheId(id: String): String {
        val clean = id.trim()
        if (SAFE_ID.matches(clean) && clean != "." && clean != "..") return clean
        return java.util.UUID.nameUUIDFromBytes(clean.toByteArray(Charsets.UTF_8)).toString()
    }

    fun decode(raw: String): List<SubscriptionProfile> {
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val array = org.json.JSONArray(raw)
            (0 until array.length()).mapNotNull { index ->
                val obj = array.optJSONObject(index) ?: return@mapNotNull null
                val url = obj.optString("url")
                if (url.isBlank()) return@mapNotNull null
                SubscriptionProfile(
                    id = obj.optString("id").ifBlank { cacheId(url) },
                    name = obj.optString("name").ifBlank { "订阅" },
                    url = url,
                    lastUpdateAt = obj.optLong("lastUpdateAt", 0L),
                    nodeCount = obj.optInt("nodeCount", 0),
                    autoUpdateMinutes = if (obj.has("autoUpdateMinutes")) {
                        obj.optInt("autoUpdateMinutes", 0)
                    } else {
                        obj.optInt("autoUpdateHours", 0) * 60
                    },
                    lastError = obj.optString("lastError"),
                    providerError = obj.optString("providerError"),
                    enabledAsNodeSource = obj.optBoolean("enabledAsNodeSource", true),
                    lastAttemptAt = obj.optLong("lastAttemptAt", 0L),
                    updateFailures = obj.optInt("updateFailures", 0)
                )
            }
        }.getOrDefault(emptyList())
    }

    fun encode(list: List<SubscriptionProfile>): String {
        val array = org.json.JSONArray()
        list.forEach { item ->
            array.put(
                org.json.JSONObject()
                    .put("id", item.id)
                    .put("name", item.name)
                    .put("url", item.url)
                    .put("lastUpdateAt", item.lastUpdateAt)
                    .put("nodeCount", item.nodeCount)
                    .put("autoUpdateMinutes", item.autoUpdateMinutes)
                    .put("autoUpdateHours", (item.autoUpdateMinutes + 59) / 60)
                    .put("lastError", item.lastError)
                    .put("providerError", item.providerError)
                    .put("enabledAsNodeSource", item.enabledAsNodeSource)
                    .put("lastAttemptAt", item.lastAttemptAt)
                    .put("updateFailures", item.updateFailures)
            )
        }
        return array.toString()
    }
}

sealed class AppError(override val message: String?) : Throwable(message) {
    data object CoreDown : AppError("内核未运行")
    data object Unauthorized : AppError("密钥不匹配")
    data object RootDenied : AppError("未获得 root")
    data class Network(val error: Throwable) : AppError(error.message ?: "网络错误")
    data class Protocol(val detail: String) : AppError(detail)
}
data class AppUpdateInfo(
    val version: String,
    val tag: String,
    val notes: String,
    val apkUrl: String,
    val size: Long,
    val digest: String = ""
)