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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mihomo.gateway.core.HealthLevel
import com.mihomo.gateway.core.healthLevel
import com.mihomo.gateway.ui.components.AppCard
import com.mihomo.gateway.ui.components.BottomMessage
import com.mihomo.gateway.ui.components.EmptyState
import com.mihomo.gateway.ui.components.RootResetEffect
import com.mihomo.gateway.ui.components.SearchBar
import com.mihomo.gateway.ui.components.SegmentedControl
import com.mihomo.gateway.ui.components.batteryOptimizationIgnored
import com.mihomo.gateway.ui.components.dismissMessageOnAnyTouch
import com.mihomo.gateway.ui.components.notificationsEnabled
import com.mihomo.gateway.ui.diagnostics.DiagnosticsScreen
import com.mihomo.gateway.ui.logs.LogsScreen

private enum class SettingsPage { MAIN, DIAGNOSTICS, LOGS }

@Composable
fun SettingsScreen(
    vm: SettingsViewModel = viewModel(),
    components: ComponentUpdateViewModel = viewModel()
) {
    var page by rememberSaveable { mutableStateOf(SettingsPage.MAIN) }
    var resetTick by rememberSaveable { mutableIntStateOf(0) }
    RootResetEffect {
        page = SettingsPage.MAIN
        resetTick += 1
    }

    BackHandler(enabled = page != SettingsPage.MAIN) { page = SettingsPage.MAIN }

    when (page) {
        SettingsPage.MAIN -> SettingsMain(
            vm = vm,
            components = components,
            resetTick = resetTick,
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
    resetTick: Int = 0,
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
    var dialog by remember { mutableStateOf<SettingsDialog?>(null) }
    val openDialog: (SettingsDialog) -> Unit = { target ->
        when (target) {
            SettingsDialog.GEO_HISTORY, SettingsDialog.UPDATE_HISTORY -> vm.refreshHistory()
            SettingsDialog.HEALTH -> {
                vm.refreshHealth()
                vm.refreshHealthHistory()
            }
            else -> Unit
        }
        dialog = target
    }
    var query by rememberSaveable { mutableStateOf("") }
    var settingsTab by rememberSaveable { mutableIntStateOf(0) }
    val scrollState = rememberScrollState()
    var handledResetTick by rememberSaveable { mutableIntStateOf(resetTick) }
    LaunchedEffect(resetTick) {
        if (resetTick != handledResetTick) {
            handledResetTick = resetTick
            query = ""
            settingsTab = 0
            scrollState.scrollTo(0)
        }
    }
    LaunchedEffect(settingsTab) { scrollState.scrollTo(0) }
    BackHandler(enabled = query.isNotBlank()) { query = "" }
    BackHandler(enabled = query.isBlank() && settingsTab != 0) { settingsTab = 0 }
    var notificationsGranted by remember { mutableStateOf(notificationsEnabled(context)) }
    var batteryIgnored by remember { mutableStateOf(batteryOptimizationIgnored(context)) }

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

    val searchEntries = SettingsSearch.entries(
        SettingsSearchState(
            settings = settings,
            runtimeMode = runtimeMode,
            gatewayIface = gatewayIface,
            corePrevious = corePrevious,
            notificationsGranted = notificationsGranted,
            batteryIgnored = batteryIgnored
        )
    )
    val trimmedQuery = query.trim()
    val searchResults = SettingsSearch.filter(searchEntries, trimmedQuery)

    val handleSearchCommand: (SettingsSearchCommand) -> Unit = { command ->
        when (command) {
            is SettingsSearchCommand.Open -> openDialog(command.dialog)
            is SettingsSearchCommand.Toggle -> when (command.toggle) {
                SettingsToggle.IPV6_BLOCK -> if (!settings.ipv6Gateway) {
                    vm.setBlockIpv6(!settings.blockIpv6)
                }
                SettingsToggle.IPV6_GATEWAY -> vm.setIpv6Gateway(!settings.ipv6Gateway)
                SettingsToggle.DIRECT_PRIVATE_LAN -> vm.setDirectPrivateLan(!settings.directPrivateLan)
                SettingsToggle.UDP_PROXY -> vm.setUdpProxy(!settings.udpProxy)
                SettingsToggle.UDP_PROXY_ALL -> if (settings.udpProxy) {
                    vm.setUdpProxyAll(!settings.udpProxyAll)
                }
                SettingsToggle.GEO_AUTO_UPDATE -> components.setGeoAutoUpdate(!settings.geoAutoUpdate)
                SettingsToggle.AUTO_START -> vm.setAutoStart(!settings.autoStart)
            }
            is SettingsSearchCommand.Quick -> when (command.action) {
                SettingsQuickAction.CHECK_CORE_UPDATE -> components.checkCoreUpdate()
                SettingsQuickAction.INSTALL_CORE -> components.installCore()
                SettingsQuickAction.NOTIFICATIONS -> openNotifications()
                SettingsQuickAction.BATTERY -> openBattery()
                SettingsQuickAction.IMPORT_BACKUP_FILE -> importBackupFile()
                SettingsQuickAction.LOGS -> onLogs()
                SettingsQuickAction.DIAGNOSTICS -> onDiagnostics()
            }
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
            .verticalScroll(scrollState)
    ) {
        Text("设置", style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(8.dp))
        SearchBar(
            value = query,
            onValueChange = { query = it },
            placeholder = "搜索设置"
        )
        Spacer(Modifier.height(12.dp))

        if (trimmedQuery.isNotBlank()) {
            if (searchResults.isEmpty()) {
                EmptyState("没有匹配的设置：$trimmedQuery")
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    searchResults.forEach { entry ->
                        AppCard(
                            modifier = Modifier.clickable(onClickLabel = "打开 ${entry.title}") {
                                query = ""
                                handleSearchCommand(entry.command)
                            },
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                SettingsSearch.categoryOf(entry),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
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
            SegmentedControl(
                options = listOf("运行", "应用", "诊断"),
                selectedIndex = settingsTab,
                onSelect = { settingsTab = it },
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(14.dp))

            when (settingsTab) {
                0 -> {
                    GatewaySection(
                        settings = settings,
                        runtimeMode = runtimeMode,
                        gatewayIface = gatewayIface,
                        ipv6RaBlocked = ipv6RaBlocked,
                        enabled = !busy && !componentsBusy,
                        onIpMode = { openDialog(SettingsDialog.IP_MODE) },
                        onRuntimeMode = { openDialog(SettingsDialog.RUNTIME_MODE) },
                        onGatewayIface = { openDialog(SettingsDialog.GATEWAY_IFACE) },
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
                        onRollback = { openDialog(SettingsDialog.CORE_ROLLBACK) },
                        onCheckCore = components::checkCoreUpdate,
                        onInstallCore = components::installCore,
                        onGeoHistory = { openDialog(SettingsDialog.GEO_HISTORY) },
                        onGeoAutoUpdate = components::setGeoAutoUpdate,
                        onGeoInterval = { openDialog(SettingsDialog.GEO_INTERVAL) },
                        onGeoUpdate = { openDialog(SettingsDialog.GEO_UPDATE) }
                    )
                }

                1 -> {
                    AppSection(
                        autoStart = settings.autoStart,
                        notificationsGranted = notificationsGranted,
                        batteryIgnored = batteryIgnored,
                        onAutoStart = vm::setAutoStart,
                        onBackup = { openDialog(SettingsDialog.BACKUP_SHARE) },
                        onRestore = { openDialog(SettingsDialog.RESTORE) },
                        onExportFile = { openDialog(SettingsDialog.BACKUP_EXPORT) },
                        onImportFile = importBackupFile,
                        onNotifications = openNotifications,
                        onBattery = openBattery,
                        onHelp = { openDialog(SettingsDialog.HELP) }
                    )

                    Spacer(Modifier.height(24.dp))

                    AboutSection(
                        versionName = versionName,
                        appUpdate = appUpdate,
                        appUpdateChecking = appUpdateChecking,
                        appUpdateError = appUpdateError,
                        onCheckUpdate = { openDialog(SettingsDialog.APP_UPDATE) }
                    )
                }

                else -> {
                    DiagnosticsSection(
                        health = health,
                        healthStatus = healthStatus,
                        healthDetail = health?.detail ?: settings.lastHealthDetail,
                        onLogs = onLogs,
                        onDiagnostics = onDiagnostics,
                        onHealth = { openDialog(SettingsDialog.HEALTH) },
                        onHistory = { openDialog(SettingsDialog.UPDATE_HISTORY) },
                        onCleanup = { openDialog(SettingsDialog.CLEANUP) }
                    )
                }
            }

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

    SettingsDialogHost(
        dialog = dialog,
        onDialogChange = { dialog = it },
        vm = vm,
        components = components,
        settings = settings,
        runtimeMode = runtimeMode,
        gatewayIface = gatewayIface,
        availableIfaces = availableIfaces,
        coreVersion = coreVersion,
        corePrevious = corePrevious,
        coreUpdate = coreUpdate,
        history = history,
        health = health,
        healthHistory = healthHistory,
        missingRestored = missingRestored,
        busy = busy,
        onShareBackup = performShareBackup,
        onExportBackupFile = performExportBackup
    )
}
