package com.mihomo.gateway.ui.settings

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mihomo.gateway.core.HealthLevel
import com.mihomo.gateway.core.healthLevel
import com.mihomo.gateway.di.AppContainer
import com.mihomo.gateway.model.IpMode
import com.mihomo.gateway.ui.components.BottomMessage
import com.mihomo.gateway.ui.components.SearchBar
import com.mihomo.gateway.ui.components.batteryOptimizationIgnored
import com.mihomo.gateway.ui.components.dismissMessageOnAnyTouch
import com.mihomo.gateway.ui.components.notificationsEnabled
import com.mihomo.gateway.ui.diagnostics.DiagnosticsScreen
import com.mihomo.gateway.ui.logs.LogsScreen
import kotlinx.coroutines.delay

private enum class SettingsPage { MAIN, DIAGNOSTICS, LOGS }

@Composable
fun SettingsScreen(
    vm: SettingsViewModel = viewModel(),
    components: ComponentUpdateViewModel = viewModel()
) {
    var page by rememberSaveable { mutableStateOf(SettingsPage.MAIN) }
    val popTick by AppContainer.navigator.popToRootTick.collectAsState()
    var handledPopTick by rememberSaveable { mutableIntStateOf(popTick) }
    LaunchedEffect(popTick) {
        if (popTick != handledPopTick) {
            handledPopTick = popTick
            page = SettingsPage.MAIN
        }
    }

    BackHandler(enabled = page != SettingsPage.MAIN) { page = SettingsPage.MAIN }

    when (page) {
        SettingsPage.MAIN -> SettingsMain(
            vm = vm,
            components = components,
            onDiagnostics = { page = SettingsPage.DIAGNOSTICS },
            onLogs = { page = SettingsPage.LOGS }
        )

        SettingsPage.DIAGNOSTICS -> DiagnosticsScreen(onBack = { page = SettingsPage.MAIN })
        SettingsPage.LOGS -> LogsScreen(onBack = { page = SettingsPage.MAIN })
    }
}

@Composable
private fun SettingsMain(
    vm: SettingsViewModel,
    components: ComponentUpdateViewModel,
    onDiagnostics: () -> Unit,
    onLogs: () -> Unit
) {
    val settings by vm.settings.collectAsState()
    val settingsMessage by vm.message.collectAsState()
    val componentMessage by components.message.collectAsState()
    val message = settingsMessage ?: componentMessage
    val busy by vm.busy.collectAsState()
    val componentsBusy by components.busy.collectAsState()
    val ipv6RaBlocked by vm.ipv6RaBlocked.collectAsState()
    val coreVersion by components.coreVersion.collectAsState()
    val corePrevious by components.corePrevious.collectAsState()
    val coreUpdate by components.coreUpdate.collectAsState()
    val coreProgress by components.coreProgress.collectAsState()
    val health by vm.health.collectAsState()
    val geoVersion by components.geoVersion.collectAsState()
    val geoProgress by components.geoProgress.collectAsState()
    val appUpdate by vm.appUpdate.collectAsState()
    val appUpdateChecking by vm.appUpdateChecking.collectAsState()
    val appUpdateError by vm.appUpdateError.collectAsState()
    val runtimeMode by vm.runtimeMode.collectAsState()
    val gatewayIface by vm.gatewayIface.collectAsState()
    val availableIfaces by vm.availableIfaces.collectAsState()
    val history by vm.history.collectAsState()
    val healthHistory by vm.healthHistory.collectAsState()
    val missingRestored by vm.missingRestored.collectAsState()
    val healthStatus = when (health?.healthLevel() ?: healthLevel(
        settings.lastHealthAt,
        settings.lastHealthOk,
        settings.lastHealthHasGateway
    )) {
        HealthLevel.UNKNOWN -> "未检查"
        HealthLevel.NOT_READY -> "未就绪"
        HealthLevel.OK -> "正常"
        HealthLevel.ERROR -> "异常"
    }

    LaunchedEffect(Unit) {
        vm.refreshIpv6Capability()
        components.refreshComponentVersions()
    }

    val context = LocalContext.current
    var showCleanup by remember { mutableStateOf(false) }
    var showGeoUpdate by remember { mutableStateOf(false) }
    var showGeoInterval by remember { mutableStateOf(false) }
    var showGeoHistory by remember { mutableStateOf(false) }
    var showUpdateHistory by remember { mutableStateOf(false) }
    var showCoreRollback by remember { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var showHealth by remember { mutableStateOf(false) }
    var showRestore by remember { mutableStateOf(false) }
    var restoreJson by remember { mutableStateOf("") }
    var showIpMode by remember { mutableStateOf(false) }
    var showRuntimeMode by remember { mutableStateOf(false) }
    var showGatewayIface by remember { mutableStateOf(false) }
    var showAppUpdate by remember { mutableStateOf(false) }
    var showHelp by remember { mutableStateOf(false) }
    var notificationsGranted by remember { mutableStateOf(notificationsEnabled(context)) }
    var batteryIgnored by remember { mutableStateOf(batteryOptimizationIgnored(context)) }
    var pendingBackupAction by remember { mutableStateOf<String?>(null) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        notificationsGranted = notificationsEnabled(context)
    }
    val exportBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(vm.buildBackup().toByteArray(Charsets.UTF_8))
                } ?: error("无法写入文件")
            }.onSuccess {
                vm.showMessage("备份文件已导出")
            }.onFailure {
                vm.showMessage("导出失败: ${it.message}")
            }
        }
    }
    val importBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)
                    ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                    ?: error("无法读取文件")
            }.onSuccess { vm.restoreBackup(it) }
                .onFailure { vm.showMessage("读取失败: ${it.message}") }
        }
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                notificationsGranted = notificationsEnabled(context)
                batteryIgnored = batteryOptimizationIgnored(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val versionName = remember {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull() ?: "-"
    }

    val performShareBackup: () -> Unit = {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, vm.buildBackup())
        }
        context.startActivity(Intent.createChooser(send, "备份配置"))
    }
    val performExportBackup: () -> Unit = {
        val date = java.text.SimpleDateFormat("yyyyMMdd-HHmm", java.util.Locale.getDefault())
            .format(java.util.Date())
        runCatching { exportBackupLauncher.launch("NODUS-backup-$date.json") }
            .onFailure { vm.showMessage("导出失败: ${it.message}") }
    }
    val shareBackup: () -> Unit = { pendingBackupAction = "share" }
    val exportBackupFile: () -> Unit = { pendingBackupAction = "file" }
    val importBackupFile: () -> Unit = {
        runCatching { importBackupLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) }
            .onFailure { vm.showMessage("读取失败: ${it.message}") }
    }
    val openNotifications: () -> Unit = {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                )
            }.onFailure { vm.showMessage("无法打开通知设置: ${it.message}") }
        }
    }
    val openBattery: () -> Unit = {
        if (batteryOptimizationIgnored(context)) {
            runCatching {
                context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }.onFailure { vm.showMessage("无法打开电池优化设置: ${it.message}") }
        } else {
            val request = Intent(
                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                Uri.parse("package:${context.packageName}")
            )
            runCatching { context.startActivity(request) }.onFailure {
                runCatching {
                    context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                }.onFailure { err -> vm.showMessage("无法打开电池优化设置: ${err.message}") }
            }
        }
    }

    val searchEntries = listOf(
        SettingsSearchEntry("节点地址族", "当前：${settings.ipMode.label}", "ip ipv6 地址族 dns", { showIpMode = true }),
        SettingsSearchEntry("运行模式", "当前：${runtimeLabel(runtimeMode)}", "规则 全局 直连 rule global direct", { showRuntimeMode = true }),
        SettingsSearchEntry("网关接口", "当前：${gatewayIface.ifBlank { "自动" }}", "网卡 iface 热点 lan wlan", { showGatewayIface = true }),
        SettingsSearchEntry(
            "IPv6 拦截",
            "当前：${if (settings.blockIpv6) "开" else "关"}",
            "ipv6 block 拦截",
            { if (!settings.ipv6Gateway) vm.setBlockIpv6(!settings.blockIpv6) }
        ),
        SettingsSearchEntry(
            "局域网 IPv6 代理",
            "当前：${if (settings.ipv6Gateway) "开" else "关"}",
            "ipv6 代理 tproxy ula",
            { vm.setIpv6Gateway(!settings.ipv6Gateway) }
        ),
        SettingsSearchEntry(
            "内网直连",
            "当前：${if (settings.directPrivateLan) "开" else "关"}",
            "局域网 内网 直连 direct private lan",
            { vm.setDirectPrivateLan(!settings.directPrivateLan) }
        ),
        SettingsSearchEntry(
            "UDP/QUIC 代理（实验）",
            "当前：${if (settings.udpProxy) "开" else "关"}",
            "udp quic tproxy 代理",
            { vm.setUdpProxy(!settings.udpProxy) }
        ),
        SettingsSearchEntry(
            "UDP 全量代理（实验）",
            "当前：${if (settings.udpProxyAll) "开" else "关"}",
            "udp 全量 代理",
            { if (settings.udpProxy) vm.setUdpProxyAll(!settings.udpProxyAll) }
        ),
        SettingsSearchEntry("回退上一内核", "当前上一内核：${corePrevious.ifBlank { "无" }}", "内核 core rollback 回退", { showCoreRollback = true }),
        SettingsSearchEntry("检查内核更新", "从官方 release 检查 mihomo 内核", "内核 core update 更新 mihomo", { components.checkCoreUpdate() }),
        SettingsSearchEntry("重新安装内核", "强制从 APK 重装内核、脚本和 Geo 数据", "内核 core 重装 安装", { components.installCore() }),
        SettingsSearchEntry("Geo 更新记录", "查看 Geo 上次检查与历史记录", "geo 更新 记录 历史", { vm.refreshHistory(); showGeoHistory = true }),
        SettingsSearchEntry(
            "自动更新 Geo",
            "当前：${if (settings.geoAutoUpdate) "开启" else "关闭"}",
            "geo 自动更新 geosite geoip",
            { components.setGeoAutoUpdate(!settings.geoAutoUpdate) }
        ),
        SettingsSearchEntry("Geo 更新间隔", "当前：每 ${settings.geoUpdateIntervalDays} 天", "geo 间隔 更新", { showGeoInterval = true }),
        SettingsSearchEntry("更新 Geo 数据", "下载最新 GeoIP / GeoSite", "geo geosite geoip 更新", { showGeoUpdate = true }),
        SettingsSearchEntry("更新记录", "Geo / 内核 / 应用更新与检查历史", "更新 记录 历史 geo 内核 应用", { vm.refreshHistory(); showUpdateHistory = true }),
        SettingsSearchEntry("清理运行数据", "停止网关、清除规则、删除运行目录", "清理 cleanup 卸载 删除", { showCleanup = true }),
        SettingsSearchEntry(
            "开机自启",
            "当前：${if (settings.autoStart) "开启" else "关闭"}",
            "自启 开机 启动 autostart",
            { vm.setAutoStart(!settings.autoStart) }
        ),
        SettingsSearchEntry("通知权限", if (notificationsGranted) "当前：已开启" else "当前：未授权", "通知 权限 notification", openNotifications),
        SettingsSearchEntry("电池优化白名单", if (batteryIgnored) "当前：已加入" else "当前：未设置", "电池 优化 后台 battery", openBattery),
        SettingsSearchEntry("使用帮助", "热点 / 旁路由 / 权限与排障说明", "帮助 help 教程 说明", { showHelp = true }),
        SettingsSearchEntry("备份配置", "规则、设置、本地策略与订阅元数据", "备份 导出 分享 backup", shareBackup),
        SettingsSearchEntry("导出备份文件", "保存配置 JSON 到文件", "备份 导出 文件 backup", exportBackupFile),
        SettingsSearchEntry("恢复配置", "粘贴备份 JSON 并导入", "恢复 导入 备份 restore", { showRestore = true }),
        SettingsSearchEntry("从文件恢复", "选择备份 JSON 文件并导入", "恢复 导入 文件 restore", importBackupFile),
        SettingsSearchEntry("日志", "实时输出 / 搜索 / 导出", "日志 log 排障", onLogs),
        SettingsSearchEntry("内核 / DNS / 规则快照", "root 命令与内核状态", "诊断 快照 diagnostics", onDiagnostics),
        SettingsSearchEntry("运行健康", "检查 DNS、端口、代理与规则", "健康 health 检查 诊断", {
            showHealth = true
            vm.refreshHealth()
            vm.refreshHealthHistory()
        }),
        SettingsSearchEntry("检查应用更新", "从 GitHub Releases 检查新版本", "应用 app 更新 version", { showAppUpdate = true })
    )
    val trimmedQuery = query.trim()
    val searchResults = if (trimmedQuery.isBlank()) {
        emptyList()
    } else {
        searchEntries.filter {
            it.title.contains(trimmedQuery, true) ||
                it.subtitle.contains(trimmedQuery, true) ||
                it.keywords.contains(trimmedQuery, true)
        }
    }

    // 操作提示几秒后自动消失（两个 ViewModel 的提示共用这一条）
    Box(
        Modifier
            .fillMaxSize()
            .dismissMessageOnAnyTouch {
                vm.clearMessage()
                components.clearMessage()
            }
    ) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
            .verticalScroll(rememberScrollState())
    ) {
        Spacer(Modifier.height(4.dp))
        SearchBar(
            value = query,
            onValueChange = { query = it },
            placeholder = "搜索设置（如 IPv6、备份、内核）"
        )
        Spacer(Modifier.height(14.dp))

        if (trimmedQuery.isNotBlank()) {
            if (searchResults.isEmpty()) {
                Text(
                    "没有匹配的设置：$trimmedQuery",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 16.dp)
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    searchResults.forEach { entry ->
                        val resultShape = RoundedCornerShape(16.dp)
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(resultShape)
                                .background(MaterialTheme.colorScheme.surface)
                                .border(
                                    1.dp,
                                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                                    resultShape
                                )
                                .clickable(onClickLabel = "打开 ${entry.title}") {
                                    query = ""
                                    entry.action()
                                }
                                .padding(horizontal = 16.dp, vertical = 12.dp)
                        ) {
                            Text(
                                entry.title,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = androidx.compose.ui.text.font.FontWeight.Medium
                            )
                            Text(
                                entry.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        } else {

        GatewaySection(
            settings = settings,
            runtimeMode = runtimeMode,
            gatewayIface = gatewayIface,
            ipv6RaBlocked = ipv6RaBlocked,
            enabled = !busy && !componentsBusy,
            onIpMode = { showIpMode = true },
            onRuntimeMode = { showRuntimeMode = true },
            onGatewayIface = { showGatewayIface = true },
            onBlockIpv6 = vm::setBlockIpv6,
            onIpv6Gateway = vm::setIpv6Gateway,
            onDirectPrivateLan = vm::setDirectPrivateLan,
            onUdpProxy = vm::setUdpProxy,
            onUdpProxyAll = vm::setUdpProxyAll
        )

        Spacer(Modifier.height(24.dp))

        ComponentsSection(
            coreVersion = coreVersion,
            corePrevious = corePrevious,
            coreProgress = coreProgress,
            geoVersion = geoVersion,
            geoProgress = geoProgress,
            geoAutoUpdate = settings.geoAutoUpdate,
            geoIntervalDays = settings.geoUpdateIntervalDays,
            geoLastResult = settings.geoLastResult,
            geoLastVersion = settings.geoLastVersion,
            busy = busy || componentsBusy,
            onRollback = { showCoreRollback = true },
            onCheckCore = components::checkCoreUpdate,
            onInstallCore = components::installCore,
            onGeoHistory = { vm.refreshHistory(); showGeoHistory = true },
            onGeoAutoUpdate = components::setGeoAutoUpdate,
            onGeoInterval = { showGeoInterval = true },
            onGeoUpdate = { showGeoUpdate = true },
            onUpdateHistory = { vm.refreshHistory(); showUpdateHistory = true },
            onCleanup = { showCleanup = true }
        )

        Spacer(Modifier.height(24.dp))

        AppSection(
            autoStart = settings.autoStart,
            notificationsGranted = notificationsGranted,
            batteryIgnored = batteryIgnored,
            onAutoStart = vm::setAutoStart,
            onBackup = shareBackup,
            onRestore = { showRestore = true },
            onExportFile = exportBackupFile,
            onImportFile = importBackupFile,
            onNotifications = openNotifications,
            onBattery = openBattery,
            onHelp = { showHelp = true }
        )

        Spacer(Modifier.height(24.dp))

        DiagnosticsSection(
            health = health,
            healthStatus = healthStatus,
            healthDetail = health?.detail ?: settings.lastHealthDetail,
            onLogs = onLogs,
            onDiagnostics = onDiagnostics,
            onHealth = {
                showHealth = true
                vm.refreshHealth()
                vm.refreshHealthHistory()
            }
        )

        Spacer(Modifier.height(24.dp))

        AboutSection(
            versionName = versionName,
            appUpdate = appUpdate,
            appUpdateChecking = appUpdateChecking,
            appUpdateError = appUpdateError,
            onCheckUpdate = { showAppUpdate = true }
        )

        Spacer(Modifier.height(12.dp))
        }
    }
    BottomMessage(
        message = message,
        onDismiss = {
            vm.clearMessage()
            components.clearMessage()
        },
        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 88.dp)
    )
    }

    if (showIpMode) {
        OptionDialog(
            title = "节点地址族",
            options = IpMode.entries.map { it.name to it.label },
            selectedKey = settings.ipMode.name,
            descriptions = IpMode.entries.associate { it.name to ipModeDescription(it) },
            onSelect = {
                showIpMode = false
                vm.setMode(IpMode.valueOf(it))
            },
            onDismiss = { showIpMode = false }
        )
    }

    if (showRuntimeMode) {
        OptionDialog(
            title = "运行模式",
            options = listOf(
                "rule" to "规则",
                "global" to "全局",
                "direct" to "直连"
            ),
            selectedKey = runtimeMode,
            descriptions = mapOf(
                "rule" to "按分流规则决定走代理还是直连",
                "global" to "全部流量走代理",
                "direct" to "全部流量不走代理"
            ),
            onSelect = {
                showRuntimeMode = false
                vm.setRuntimeMode(it)
            },
            onDismiss = { showRuntimeMode = false }
        )
    }

    if (showGatewayIface) {
        val ifaceOptions = (listOf("" to "自动检测") + availableIfaces.map { it to it })
        OptionDialog(
            title = "网关接口",
            options = ifaceOptions + if (gatewayIface.isNotBlank() && availableIfaces.none { it == gatewayIface }) {
                listOf(gatewayIface to "$gatewayIface（当前配置）")
            } else emptyList(),
            selectedKey = gatewayIface,
            descriptions = buildMap {
                put("", "自动匹配热点 / LAN 网卡；多网卡时可手动指定")
                availableIfaces.forEach { put(it, "只对该接口下发透明代理规则") }
            },
            onSelect = {
                showGatewayIface = false
                vm.setGatewayInterface(it)
            },
            onDismiss = { showGatewayIface = false }
        )
    }

    if (showRestore) {
        RestoreConfigDialog(
            json = restoreJson,
            onJsonChange = { restoreJson = it },
            onConfirm = {
                showRestore = false
                vm.restoreBackup(restoreJson)
            },
            onDismiss = { showRestore = false }
        )
    }

    if (missingRestored.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { vm.dismissMissingRestored() },
            title = { Text("部分订阅缺少缓存") },
            text = {
                Text(
                    buildString {
                        append("恢复备份后发现以下订阅没有本地缓存：\n\n")
                        append(missingRestored.take(8).joinToString("\n") { "· $it" })
                        if (missingRestored.size > 8) {
                            append("\n… 另有 ${missingRestored.size - 8} 个")
                        }
                        append("\n\n是否立即重新下载这些订阅的缓存与 Provider 节点？")
                    }
                )
            },
            confirmButton = {
                TextButton(onClick = { vm.redownloadMissingRestored() }, enabled = !busy) {
                    Text(if (busy) "下载中…" else "立即下载")
                }
            },
            dismissButton = {
                TextButton(onClick = { vm.dismissMissingRestored() }) { Text("稍后") }
            }
        )
    }

    pendingBackupAction?.let { action ->
        AlertDialog(
            onDismissRequest = { pendingBackupAction = null },
            title = { Text("备份包含敏感信息") },
            text = {
                Text(
                    "备份 JSON 为明文，包含订阅链接（可能含 token）、设备 MAC / 局域网 IP、" +
                        "设备与域名策略以及应用设置。\n\n请仅分享或保存到可信位置，避免公开上传。"
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingBackupAction = null
                    if (action == "share") performShareBackup() else performExportBackup()
                }) { Text(if (action == "share") "继续分享" else "继续导出") }
            },
            dismissButton = {
                TextButton(onClick = { pendingBackupAction = null }) { Text("取消") }
            }
        )
    }

    if (showHealth) {
        HealthDialog(
            health = health,
            ipv6Gateway = settings.ipv6Gateway,
            history = healthHistory,
            onDismiss = { showHealth = false }
        )
    }

    coreUpdate?.let { info ->
        CoreUpdateDialog(
            info = info,
            currentVersion = coreVersion,
            onInstall = components::installCoreUpdate,
            onDismiss = components::dismissCoreUpdate
        )
    }

    if (showCoreRollback) {
        CoreRollbackDialog(
            currentVersion = coreVersion,
            previousVersion = corePrevious,
            onConfirm = {
                showCoreRollback = false
                components.rollbackCore()
            },
            onDismiss = { showCoreRollback = false }
        )
    }

    if (showGeoHistory) {
        GeoHistoryDialog(
            settings = settings,
            history = history,
            onDismiss = { showGeoHistory = false }
        )
    }

    if (showUpdateHistory) {
        UpdateHistoryDialog(
            records = history,
            onDismiss = { showUpdateHistory = false }
        )
    }

    if (showGeoInterval) {
        GeoIntervalDialog(
            days = settings.geoUpdateIntervalDays,
            onSelect = {
                showGeoInterval = false
                components.setGeoUpdateInterval(it)
            },
            onDismiss = { showGeoInterval = false }
        )
    }

    if (showGeoUpdate) {
        GeoUpdateDialog(
            onConfirm = {
                showGeoUpdate = false
                components.updateGeo()
            },
            onDismiss = { showGeoUpdate = false }
        )
    }

    if (showAppUpdate) {
        AppUpdateDialog(onDismiss = { showAppUpdate = false })
    }

    if (showHelp) {
        HelpDialog(onDismiss = { showHelp = false })
    }

    if (showCleanup) {
        CleanupDialog(
            onConfirm = {
                showCleanup = false
                vm.cleanup()
            },
            onDismiss = { showCleanup = false }
        )
    }
}

private data class SettingsSearchEntry(
    val title: String,
    val subtitle: String,
    val keywords: String,
    val action: () -> Unit
)
