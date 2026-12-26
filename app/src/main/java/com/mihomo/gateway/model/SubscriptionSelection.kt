package com.mihomo.gateway.model

/**
 * 订阅选择状态（模板订阅 / activeSubId / 兼容旧字段 subName / fallbackSubId）的唯一修改入口。
 * 避免订阅切换、失败转移、删除、备份恢复各自拼装 AppSettings.copy 造成字段遗漏。
 */
object SubscriptionSelection {

    /** 设为当前模板订阅；未显式给备用时，自动清除指向自身的备用。 */
    fun activate(
        current: AppSettings,
        id: String,
        name: String,
        fallbackId: String = current.fallbackSubId.takeUnless { it == id }.orEmpty()
    ): AppSettings = current.copy(
        activeSubId = id,
        templateSubId = id,
        subName = name,
        fallbackSubId = fallbackId
    )

    /** 清空当前模板订阅选择（可同时清旧版兼容的订阅 URL）。 */
    fun clear(
        current: AppSettings,
        clearLegacyUrl: Boolean = false,
        fallbackId: String = ""
    ): AppSettings = current.copy(
        activeSubId = "",
        templateSubId = "",
        subName = "",
        subscriptionUrl = if (clearLegacyUrl) "" else current.subscriptionUrl,
        fallbackSubId = fallbackId
    )

    fun fallback(current: AppSettings, id: String): AppSettings =
        current.copy(fallbackSubId = id)

    fun legacyMeta(current: AppSettings, name: String, url: String): AppSettings =
        current.copy(subName = name, subscriptionUrl = url)

    data class RestoredSelection(
        val activeId: String,
        val activeName: String,
        val fallbackId: String
    )

    /**
     * 计算备份恢复后的订阅选择：校验订阅 ID 仍存在，避免备用等于当前，
     * 并优先使用备份里的字段、缺失时回退到当前设置。
     */
    fun resolveRestore(
        restoredSubs: String,
        requestedTemplateId: String?,
        requestedActiveId: String?,
        requestedFallbackId: String?,
        requestedName: String?,
        current: AppSettings
    ): RestoredSelection {
        val profiles = SubscriptionCodec.decode(restoredSubs)
        val restoredIds = profiles.map { it.id }.toSet()
        val activeId = (requestedTemplateId ?: requestedActiveId ?: current.templateId)
            .takeIf { it.isNotBlank() && it in restoredIds }
            ?: current.templateId.takeIf { it in restoredIds }
            ?: restoredIds.firstOrNull().orEmpty()
        val fallbackId = (requestedFallbackId ?: current.fallbackSubId)
            .takeIf { it.isNotBlank() && it != activeId && it in restoredIds }
            .orEmpty()
        val activeName = profiles.firstOrNull { it.id == activeId }
            ?.name
            ?.takeIf { it.isNotBlank() }
            ?: requestedName
            ?: current.subName
        return RestoredSelection(activeId, activeName, fallbackId)
    }
}
