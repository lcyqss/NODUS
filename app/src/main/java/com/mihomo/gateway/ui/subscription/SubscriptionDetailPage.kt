package com.mihomo.gateway.ui.subscription

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.mihomo.gateway.model.ProviderMeta
import com.mihomo.gateway.model.SubscriptionContribution
import com.mihomo.gateway.model.SubscriptionNodeCounts
import com.mihomo.gateway.model.SubscriptionProfile
import com.mihomo.gateway.model.SubscriptionRetryPolicy
import com.mihomo.gateway.ui.components.SettingsDivider
import com.mihomo.gateway.ui.components.SettingsGroup
import com.mihomo.gateway.ui.components.SettingsRow
import com.mihomo.gateway.ui.components.SubPageHeader

/**
 * 单个订阅的详情：名称/链接、自动更新、Provider（只读）、立即更新、设为当前、删除。
 * Provider 元数据来自该订阅的缓存配置；健康检查仅当前订阅可用。
 */
@Composable
fun SubscriptionDetailPage(
    profile: SubscriptionProfile,
    active: Boolean,
    fallback: Boolean,
    busy: Boolean,
    switching: Boolean,
    message: String?,
    providerChecking: String?,
    onBack: () -> Unit,
    onSave: (String, String) -> Unit,
    onSaveAndUpdate: (String, String) -> Unit,
    onSetInterval: (Int) -> Unit,
    onToggleFallback: () -> Unit,
    onToggleNodeSource: () -> Unit,
    onRefreshReferencedBranches: () -> Unit,
    onDelete: () -> Unit,
    onProviderHealthCheck: (String) -> Unit,
    loadProviders: suspend () -> List<ProviderMeta>,
    contribution: SubscriptionContribution? = null,
    providerRefreshTick: Int = 0,
    providerRefreshing: Boolean = false,
    providerRefreshingName: String? = null,
    onRefreshProviders: (() -> Unit)? = null,
    onRefreshProvider: ((String) -> Unit)? = null
) {
    var name by rememberSaveable(profile.id) { mutableStateOf(profile.name) }
    var url by rememberSaveable(profile.id) { mutableStateOf(profile.url) }
    var urlVisible by rememberSaveable(profile.id) { mutableStateOf(false) }
    var intervalMenu by remember { mutableStateOf(false) }
    var customInterval by rememberSaveable { mutableStateOf(false) }
    var customMinutes by rememberSaveable { mutableStateOf(10) }
    var confirmDelete by remember { mutableStateOf(false) }
    var showDiscardConfirm by remember { mutableStateOf(false) }
    val hasUnsavedEdits = name != profile.name || url != profile.url
    val requestBack = {
        if (hasUnsavedEdits) showDiscardConfirm = true else onBack()
    }
    BackHandler(onBack = requestBack)
    var pendingUrlSave by remember { mutableStateOf<Triple<String, String, Boolean>?>(null) }
    var providers by remember(profile.id) { mutableStateOf<List<ProviderMeta>>(emptyList()) }
    var providersLoaded by remember(profile.id) { mutableStateOf(false) }

    LaunchedEffect(profile.id, profile.lastUpdateAt, profile.url, profile.providerError, providerRefreshTick) {
        providers = runCatching { loadProviders() }.getOrDefault(emptyList())
        providersLoaded = true
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
            .verticalScroll(rememberScrollState())
    ) {
        SubPageHeader(
            title = profile.name,
            subtitle = when {
                active -> "当前模板订阅"
                fallback -> "默认备用订阅"
                !profile.enabledAsNodeSource -> "节点源订阅（已暂停）"
                else -> "节点源订阅"
            },
            onBack = requestBack
        )

        Spacer(Modifier.height(12.dp))

        message?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(8.dp))
        }
        if (profile.lastError.isNotBlank()) {
            Text(
                "上次更新失败：${profile.lastError}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
            Spacer(Modifier.height(8.dp))
        }
        if (profile.providerError.isNotBlank()) {
            Text(
                "Provider 缓存：${profile.providerError}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
            Spacer(Modifier.height(8.dp))
        }

        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text("名称") },
            singleLine = true,
            readOnly = busy,
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(Modifier.height(8.dp))

        OutlinedTextField(
            value = url,
            onValueChange = { url = it },
            label = { Text("订阅链接") },
            singleLine = true,
            readOnly = busy,
            visualTransformation = if (urlVisible) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                TextButton(onClick = { urlVisible = !urlVisible }) {
                    Text(if (urlVisible) "隐藏" else "显示")
                }
            },
            supportingText = {
                Text("默认隐藏，可能包含订阅令牌")
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(Modifier.height(8.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(
                onClick = {
                    if (url.trim() != profile.url) pendingUrlSave = Triple(name, url, false)
                    else onSave(name, url)
                },
                enabled = !busy && (name != profile.name || url != profile.url)
            ) { Text("保存") }
            OutlinedButton(
                onClick = {
                    if (url.trim() != profile.url) pendingUrlSave = Triple(name, url, true)
                    else onSaveAndUpdate(name, url)
                },
                enabled = !busy && !switching
            ) { Text("保存并更新") }
        }

        Spacer(Modifier.height(16.dp))

        SettingsGroup("更新") {
            SettingsRow(
                title = "自动更新",
                value = intervalLabel(profile.autoUpdateMinutes),
                enabled = !busy,
                onClick = { intervalMenu = true }
            )
            Box {
                DropdownMenu(expanded = intervalMenu, onDismissRequest = { intervalMenu = false }) {
                    AutoUpdateOptions.forEach { minutes ->
                        DropdownMenuItem(
                            text = { Text(intervalLabel(minutes)) },
                            onClick = {
                                intervalMenu = false
                                onSetInterval(minutes)
                            }
                        )
                    }
                    DropdownMenuItem(
                        text = { Text("自定义…") },
                        onClick = {
                            intervalMenu = false
                            customMinutes = customIntervalStart(profile.autoUpdateMinutes)
                            customInterval = true
                        }
                    )
                }
            }
            SettingsDivider()
            SettingsRow(
                title = "上次更新",
                value = if (profile.lastUpdateAt <= 0) "从未" else formatTime(profile.lastUpdateAt),
                showChevron = false
            )
            SettingsDivider()
            SettingsRow(
                title = "上次尝试",
                subtitle = if (profile.updateFailures > 0) "连续失败 ${profile.updateFailures} 次" else null,
                value = if (profile.lastAttemptAt <= 0) "从未" else formatTime(profile.lastAttemptAt),
                showChevron = false
            )
            if (profile.autoUpdateMinutes > 0) {
                SettingsDivider()
                val nextAt = SubscriptionRetryPolicy.nextAttemptAt(profile)
                SettingsRow(
                    title = "下次自动更新",
                    subtitle = if (profile.updateFailures > 0) "失败退避中" else null,
                    value = if (nextAt == Long.MAX_VALUE) "-" else formatTime(nextAt),
                    showChevron = false
                )
            }
            SettingsDivider()
            SettingsRow(
                title = "配置内节点数",
                value = if (profile.nodeCount > 0) "${profile.nodeCount}" else "未知",
                showChevron = false
            )
            if (providersLoaded && providers.isNotEmpty()) {
                val totalNodes = SubscriptionNodeCounts.total(profile.nodeCount, providers)
                val unknownProviders = providers.any { it.nodeCount < 0 }
                SettingsDivider()
                SettingsRow(
                    title = "节点总数",
                    subtitle = if (unknownProviders) "部分 Provider 节点数未知，仅统计已确认节点" else null,
                    value = totalNodes?.let { "$it" } ?: "未知",
                    showChevron = false
                )
            }
            if (contribution != null) {
                SettingsDivider()
                SettingsRow(
                    title = "节点池贡献",
                    subtitle = "本地节点 / Provider 节点",
                    value = "${contribution.localNodes} / ${contribution.providerNodes}",
                    showChevron = false
                )
                SettingsDivider()
                SettingsRow(
                    title = "被设备/域名策略引用",
                    subtitle = if (contribution.referencedBranches > 0) {
                        "按最新节点池刷新策略快照"
                    } else {
                        "暂无设备 / 域名策略引用"
                    },
                    value = "${contribution.referencedBranches} 个",
                    enabled = !busy && contribution.referencedBranches > 0,
                    onClick = onRefreshReferencedBranches
                )
            }
            if (!active) {
                SettingsDivider()
                SettingsRow(
                    title = "节点池贡献",
                    subtitle = "暂停后不再参与策略节点选择，保留订阅缓存",
                    value = if (profile.enabledAsNodeSource) "已启用" else "已暂停",
                    enabled = !busy,
                    onClick = onToggleNodeSource
                )
            }
            if (!active) {
                SettingsDivider()
                SettingsRow(
                    title = "默认备用",
                    subtitle = "删除当前模板时优先切换到它",
                    value = if (fallback) "已设置" else null,
                    enabled = !busy,
                    onClick = onToggleFallback
                )
            }
        }

        Spacer(Modifier.height(16.dp))

        SettingsGroup("节点供应商（Provider）") {
            when {
                !providersLoaded -> SettingsRow(title = "加载中…", showChevron = false)
                providers.isEmpty() -> SettingsRow(
                    title = "该订阅未使用 proxy-providers",
                    subtitle = "节点直接写在订阅配置中，属于正常情况",
                    showChevron = false
                )
                else -> providers.forEachIndexed { index, provider ->
                    SettingsRow(
                        title = provider.name,
                        subtitle = providerSubtitle(provider),
                        showChevron = false,
                        trailing = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (onRefreshProvider != null) {
                                    TextButton(
                                        onClick = { onRefreshProvider(provider.name) },
                                        enabled = !busy && !providerRefreshing && providerRefreshingName != provider.name,
                                        modifier = Modifier.height(28.dp),
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                                    ) {
                                        if (providerRefreshingName == provider.name) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(12.dp),
                                                strokeWidth = 2.dp
                                            )
                                        } else {
                                            Text("刷新", style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                }
                                if (active) {
                                    TextButton(
                                        onClick = { onProviderHealthCheck(provider.name) },
                                        enabled = !busy && !providerRefreshing && providerChecking != provider.name,
                                        modifier = Modifier.height(28.dp),
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                                    ) {
                                        if (providerChecking == provider.name) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(12.dp),
                                                strokeWidth = 2.dp
                                            )
                                        } else {
                                            Text("检测", style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                }
                            }
                        }
                    )
                    if (index != providers.lastIndex) SettingsDivider()
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        if (onRefreshProviders != null) {
            OutlinedButton(
                onClick = onRefreshProviders,
                enabled = !busy,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    when {
                        providerRefreshing -> "Provider 刷新中…"
                        providers.isEmpty() -> "刷新 Provider 缓存"
                        else -> "刷新全部 Provider 缓存"
                    }
                )
            }
            Spacer(Modifier.height(8.dp))
        }
        Spacer(Modifier.height(16.dp))

        TextButton(
            onClick = { confirmDelete = true },
            enabled = !busy,
            modifier = Modifier.align(Alignment.Start)
        ) {
            Text("删除订阅", color = MaterialTheme.colorScheme.error)
        }

        Spacer(Modifier.height(12.dp))
    }

    if (showDiscardConfirm) {
        DiscardEditsDialog(
            onConfirmDiscard = {
                showDiscardConfirm = false
                onBack()
            },
            onDismiss = { showDiscardConfirm = false }
        )
    }

    pendingUrlSave?.let { (saveName, saveUrl, alsoUpdate) ->
        PendingUrlSaveDialog(
            profileName = profile.name,
            referencedBranches = contribution?.referencedBranches ?: 0,
            alsoUpdate = alsoUpdate,
            onConfirm = {
                pendingUrlSave = null
                if (alsoUpdate) onSaveAndUpdate(saveName, saveUrl) else onSave(saveName, saveUrl)
            },
            onDismiss = { pendingUrlSave = null }
        )
    }

    if (confirmDelete) {
        ConfirmDeleteSubscriptionDialog(
            message = if (active) {
                "「${profile.name}」是当前订阅，删除后会自动切换到剩余订阅；没有剩余订阅则保留当前节点配置。"
            } else {
                "将删除「${profile.name}」及其缓存配置。"
            },
            onConfirm = {
                confirmDelete = false
                onDelete()
            },
            onDismiss = { confirmDelete = false }
        )
    }

    if (customInterval) {
        CustomIntervalDialog(
            minutes = customMinutes,
            onMinutesChange = { customMinutes = it },
            onConfirm = {
                onSetInterval(customMinutes)
                customInterval = false
            },
            onDismiss = { customInterval = false }
        )
    }
}
