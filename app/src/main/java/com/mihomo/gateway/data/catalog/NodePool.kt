package com.mihomo.gateway.data.catalog

import com.mihomo.gateway.model.ProxyNames
import com.mihomo.gateway.model.SubscriptionCodec
import java.security.MessageDigest
import org.yaml.snakeyaml.Yaml
import org.yaml.snakeyaml.constructor.SafeConstructor

/** 订阅缓存中的一个可池化代理定义（本地 proxies 或 Provider 节点）。 */
data class PoolProxyDefinition(
    val sourceName: String,
    val type: String,
    val fields: Map<String, Any?>,
    val fromProvider: Boolean = false
)

/** 订阅内声明的远程 Provider 来源。 */
data class ProviderSource(
    val name: String,
    val url: String,
    val key: String,
    val intervalSec: Int = 0
)

/** 按 Provider 粒度保存的远程节点缓存，失败时只替换成功项，避免丢失其他 Provider 旧节点。 */
data class ProviderCacheEntry(
    val key: String,
    val name: String,
    val urlHash: String = "",
    val updatedAt: Long = 0L,
    val definitions: List<PoolProxyDefinition> = emptyList(),
    val etag: String = "",
    val lastModified: String = "",
    val intervalSec: Int = 0,
    val lastError: String = ""
)

/** 解析订阅缓存中的 proxies 与 Provider payload。 */
object NodePoolParser {

    fun parse(text: String): List<PoolProxyDefinition> {
        val root = runCatching {
            Yaml(SafeConstructor()).load<Any?>(text) as? Map<*, *>
        }.getOrNull() ?: return emptyList()
        val result = mutableListOf<PoolProxyDefinition>()
        (root["proxies"] as? List<*>)?.forEach { item ->
            definitionOf(item, fromProvider = false)?.let { result += it }
        }
        // 内联 provider（payload 列表）直接把节点写在了订阅里，也纳入节点池。
        val providers = root["proxy-providers"] as? Map<*, *>
        providers?.values?.forEach { rawProvider ->
            val provider = rawProvider as? Map<*, *> ?: return@forEach
            (provider["payload"] as? List<*>)?.forEach { item ->
                definitionOf(item, fromProvider = true)?.let { result += it }
            }
        }
        return result.distinctBy { it.fromProvider to it.sourceName }
    }

    /**
     * 合并订阅本地 inline Provider 节点与远程 Provider 侧车节点。
     * inline payload 也在订阅 YAML 中，不能只保留侧车节点。
     */
    fun mergeDefinitions(
        local: List<PoolProxyDefinition>,
        remoteProviders: List<PoolProxyDefinition>
    ): List<PoolProxyDefinition> =
        (local + remoteProviders).distinctBy { it.fromProvider to it.sourceName }

    /** 远程 Provider 返回的节点列表（标准格式为 proxies: 列表，也兼容裸列表）。 */
    fun parseProvider(text: String): List<PoolProxyDefinition> {
        val loaded = runCatching {
            Yaml(SafeConstructor()).load<Any?>(text)
        }.getOrNull() ?: return emptyList()
        val items = when (loaded) {
            is Map<*, *> -> loaded["proxies"] as? List<*>
            is List<*> -> loaded
            else -> null
        } ?: return emptyList()
        return items.mapNotNull { definitionOf(it, fromProvider = true) }
            .distinctBy { it.sourceName }
    }

    /** 订阅内可下载的远程 proxy-providers 地址。 */
    fun providerUrls(text: String): List<String> =
        providerSources(text).map { it.url }

    /** 订阅 YAML 中声明的 proxy-providers 名称（含 inline / 远程）。 */
    fun providerNames(text: String): Set<String> {
        val root = runCatching {
            Yaml(SafeConstructor()).load<Any?>(text) as? Map<*, *>
        }.getOrNull() ?: return emptySet()
        val providers = root["proxy-providers"] as? Map<*, *> ?: return emptySet()
        return providers.keys.mapNotNull { key ->
            val name = key?.toString()?.trim().orEmpty()
            name.takeIf { it.isNotBlank() }
        }.toSet()
    }

    /** 订阅内远程 Provider 名称、URL 与稳定缓存键。 */
    fun providerSources(text: String): List<ProviderSource> {
        val root = runCatching {
            Yaml(SafeConstructor()).load<Any?>(text) as? Map<*, *>
        }.getOrNull() ?: return emptyList()
        val providers = root["proxy-providers"] as? Map<*, *> ?: return emptyList()
        return providers.entries.mapNotNull { (rawName, rawProvider) ->
            val provider = rawProvider as? Map<*, *> ?: return@mapNotNull null
            val url = provider["url"]?.toString()?.trim().orEmpty()
            if (!url.startsWith("http://") && !url.startsWith("https://")) return@mapNotNull null
            val name = rawName?.toString()?.trim().orEmpty().ifBlank { "provider" }
            val intervalSec = provider["interval"]?.toString()?.trim()?.toIntOrNull()
                ?.coerceIn(0, 7 * 24 * 3600) ?: 0
            ProviderSource(name, url, NodePool.providerKey(name, url), intervalSec)
        }.distinctBy { it.key }
    }

    private fun definitionOf(raw: Any?, fromProvider: Boolean): PoolProxyDefinition? {
        val map = raw as? Map<*, *> ?: return null
        val name = map["name"]?.toString()?.trim().orEmpty()
        if (name.isBlank() || ProxyNames.isInfoNode(name)) return null
        val type = map["type"]?.toString()?.trim()?.lowercase().orEmpty()
        if (type.isBlank()) return null
        val fields = LinkedHashMap<String, Any?>()
        map.forEach { (key, value) ->
            val keyText = key?.toString() ?: return@forEach
            fields[keyText] = normalize(value)
        }
        return PoolProxyDefinition(name, type, fields, fromProvider)
    }

    private fun normalize(value: Any?): Any? = when (value) {
        is Map<*, *> -> LinkedHashMap<String, Any?>().also { out ->
            value.forEach { (key, item) -> out[key?.toString().orEmpty()] = normalize(item) }
        }
        is List<*> -> value.map { normalize(it) }
        else -> value
    }
}

/** 多订阅节点池的稳定身份与内部代理名规则。 */
object NodePool {

    const val ALIAS_PREFIX = "__nodus_pool_"

    fun key(subscriptionId: String, sourceName: String): String = "$subscriptionId:$sourceName"

    fun shortTag(subscriptionId: String): String {
        val clean = subscriptionId.filter { it.isLetterOrDigit() }.lowercase()
        return clean.take(8).ifBlank { "sub" }
    }

    /**
     * 策略节点命名规则：
     * - 模板订阅的本地节点直接使用原始节点名，与基础配置中的定义保持一致，避免重复定义；
     * - 模板 Provider 节点、其它订阅节点使用带定义指纹的内部别名，避免重名并保留旧枝干定义。
     */
    fun alias(
        subscriptionId: String,
        sourceName: String,
        isTemplate: Boolean = false,
        fromProvider: Boolean = false,
        fingerprint: String = ""
    ): String {
        if (isTemplate && !fromProvider) return sourceName
        return legacyAlias(subscriptionId, sourceName, fingerprint)
    }

    /** 旧版模板节点使用过的内部别名，用于旧规则/策略迁移与枝干快照冻结定义。 */
    fun legacyAlias(
        subscriptionId: String,
        sourceName: String,
        fingerprint: String = ""
    ): String {
        val prefix = "$ALIAS_PREFIX${shortTag(subscriptionId)}_"
        return if (fingerprint.isBlank()) "$prefix$sourceName" else "$prefix${fingerprint}_$sourceName"
    }

    fun definitionFingerprint(type: String, fields: Map<String, Any?>): String {
        val text = buildString {
            append(type)
            fields.toSortedMap().forEach { (key, value) ->
                if (key != "name") {
                    append('|').append(key).append('=').append(stableValue(value))
                }
            }
        }
        return shortHash(text, 4)
    }

    fun providerKey(name: String, url: String): String =
        "${name.ifBlank { "provider" }}:${shortHash(url, 6)}"

    fun shortHash(text: String, bytes: Int = 4): String = runCatching {
        MessageDigest.getInstance("SHA-256")
            .digest(text.toByteArray(Charsets.UTF_8))
            .take(bytes.coerceIn(1, 32))
            .joinToString("") { "%02x".format(it) }
    }.getOrDefault(text.hashCode().toUInt().toString(16))

    private fun stableValue(value: Any?): String = when (value) {
        is Map<*, *> -> value.entries
            .sortedBy { it.key?.toString().orEmpty() }
            .joinToString(",", "{", "}") { "${it.key}=${stableValue(it.value)}" }
        is List<*> -> value.joinToString(",", "[", "]") { stableValue(it) }
        else -> value?.toString().orEmpty()
    }

    fun isManagedAlias(name: String): Boolean = name.startsWith(ALIAS_PREFIX)

    fun cacheFile(filesDir: java.io.File, subscriptionId: String): java.io.File =
        java.io.File(java.io.File(filesDir, "profiles"), "${com.mihomo.gateway.model.SubscriptionCodec.cacheId(subscriptionId)}.yaml")

    fun providerSidecarFile(filesDir: java.io.File, subscriptionId: String): java.io.File =
        java.io.File(
            java.io.File(filesDir, "profiles"),
            "${com.mihomo.gateway.model.SubscriptionCodec.cacheId(subscriptionId)}.providers.json"
        )

    /** 订阅在 files/profiles 下拥有的缓存文件名，用于清理已删除订阅的孤儿缓存。 */
    fun cacheFileNames(subscriptionId: String): List<String> {
        val id = com.mihomo.gateway.model.SubscriptionCodec.cacheId(subscriptionId)
        return listOf("$id.yaml", "$id.providers.json")
    }
}

object ProviderCacheCodec {

    fun encodeEntries(entries: List<ProviderCacheEntry>): String {
        val providers = org.json.JSONArray()
        entries.forEach { entry ->
            val definitions = org.json.JSONArray()
            entry.definitions.forEach { definition ->
                definitions.put(
                    org.json.JSONObject()
                        .put("sourceName", definition.sourceName)
                        .put("type", definition.type)
                        .put("fields", encodeValue(definition.fields))
                )
            }
            providers.put(
                org.json.JSONObject()
                    .put("key", entry.key)
                    .put("name", entry.name)
                    .put("urlHash", entry.urlHash)
                    .put("updatedAt", entry.updatedAt)
                    .put("etag", entry.etag)
                    .put("lastModified", entry.lastModified)
                    .put("intervalSec", entry.intervalSec)
                    .put("lastError", entry.lastError)
                    .put("definitions", definitions)
            )
        }
        return org.json.JSONObject()
            .put("version", 2)
            .put("providers", providers)
            .toString()
    }

    fun decodeEntries(raw: String): List<ProviderCacheEntry> {
        if (raw.trimStart().startsWith("[")) {
            // 兼容旧版订阅级侧车数组
            val legacy = PoolProxyCacheCodec.decode(raw)
            return if (legacy.isEmpty()) emptyList()
            else listOf(ProviderCacheEntry(key = "", name = "", definitions = legacy))
        }
        return runCatching {
            val root = org.json.JSONObject(raw)
            val array = root.optJSONArray("providers") ?: return emptyList()
            (0 until array.length()).mapNotNull { index ->
                val obj = array.optJSONObject(index) ?: return@mapNotNull null
                val definitions = decodeDefinitionsArray(obj.optJSONArray("definitions"))
                val key = obj.optString("key")
                if (key.isBlank() && definitions.isEmpty()) return@mapNotNull null
                ProviderCacheEntry(
                    key = key,
                    name = obj.optString("name"),
                    urlHash = obj.optString("urlHash"),
                    updatedAt = obj.optLong("updatedAt", 0L),
                    definitions = definitions,
                    etag = obj.optString("etag"),
                    lastModified = obj.optString("lastModified"),
                    intervalSec = obj.optInt("intervalSec", 0),
                    lastError = obj.optString("lastError")
                )
            }
        }.getOrDefault(emptyList())
    }

    fun decodeDefinitions(raw: String): List<PoolProxyDefinition> =
        decodeEntries(raw).flatMap { it.definitions }.distinctBy { it.sourceName }

    fun decodeNodeCount(raw: String): Int = decodeDefinitions(raw).size

    private fun decodeDefinitionsArray(array: org.json.JSONArray?): List<PoolProxyDefinition> {
        if (array == null) return emptyList()
        return (0 until array.length()).mapNotNull { index ->
            val obj = array.optJSONObject(index) ?: return@mapNotNull null
            val sourceName = obj.optString("sourceName")
            val type = obj.optString("type")
            if (sourceName.isBlank() || type.isBlank()) return@mapNotNull null
            val fields = (obj.optJSONObject("fields")?.let { decodeValue(it) } as? Map<*, *>)
                ?.entries
                ?.associate { it.key?.toString().orEmpty() to it.value }
                ?: emptyMap()
            PoolProxyDefinition(sourceName, type, fields, fromProvider = true)
        }
    }

    private fun encodeValue(value: Any?): Any? = when (value) {
        is Map<*, *> -> org.json.JSONObject().also { obj ->
            value.forEach { (key, item) -> obj.put(key?.toString().orEmpty(), encodeValue(item)) }
        }
        is List<*> -> org.json.JSONArray().also { array -> value.forEach { array.put(encodeValue(it)) } }
        else -> value
    }

    private fun decodeValue(value: Any?): Any? {
        if (value == null || value == org.json.JSONObject.NULL) return null
        return when (value) {
            is org.json.JSONObject -> LinkedHashMap<String, Any?>().also { map ->
                value.keys().forEach { key -> map[key] = decodeValue(value.opt(key)) }
            }
            is org.json.JSONArray -> (0 until value.length()).map { decodeValue(value.opt(it)) }
            else -> value
        }
    }
}

/** 远程 Provider 节点定义的本地缓存编解码（旧版扁平格式）。 */
object PoolProxyCacheCodec {

    fun encode(definitions: List<PoolProxyDefinition>): String {
        val array = org.json.JSONArray()
        definitions.forEach { definition ->
            val obj = org.json.JSONObject()
                .put("sourceName", definition.sourceName)
                .put("type", definition.type)
                .put("fields", encodeValue(definition.fields))
            array.put(obj)
        }
        return array.toString()
    }

    fun decode(raw: String): List<PoolProxyDefinition> = runCatching {
        val array = org.json.JSONArray(raw)
        (0 until array.length()).mapNotNull { index ->
            val obj = array.optJSONObject(index) ?: return@mapNotNull null
            val sourceName = obj.optString("sourceName")
            val type = obj.optString("type")
            if (sourceName.isBlank() || type.isBlank()) return@mapNotNull null
            val fields = (obj.optJSONObject("fields")?.let { decodeValue(it) } as? Map<*, *>)
                ?.entries
                ?.associate { it.key?.toString().orEmpty() to it.value }
                ?: emptyMap()
            PoolProxyDefinition(sourceName, type, fields, fromProvider = true)
        }
    }.getOrDefault(emptyList())

    private fun encodeValue(value: Any?): Any? = when (value) {
        is Map<*, *> -> org.json.JSONObject().also { obj ->
            value.forEach { (key, item) -> obj.put(key?.toString().orEmpty(), encodeValue(item)) }
        }
        is List<*> -> org.json.JSONArray().also { array -> value.forEach { array.put(encodeValue(it)) } }
        else -> value
    }

    private fun decodeValue(value: Any?): Any? {
        if (value == null || value == org.json.JSONObject.NULL) return null
        return when (value) {
            is org.json.JSONObject -> LinkedHashMap<String, Any?>().also { map ->
                value.keys().forEach { key -> map[key] = decodeValue(value.opt(key)) }
            }
            is org.json.JSONArray -> (0 until value.length()).map { decodeValue(value.opt(it)) }
            else -> value
        }
    }
}
