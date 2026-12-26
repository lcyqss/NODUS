package com.mihomo.gateway.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.mihomo.gateway.core.HealthReport
import com.mihomo.gateway.model.AppSettings
import com.mihomo.gateway.model.ConnectionInfo
import com.mihomo.gateway.model.CustomRule
import com.mihomo.gateway.model.DomainMatchKind
import com.mihomo.gateway.model.DomainPattern
import com.mihomo.gateway.model.DomainPolicy
import com.mihomo.gateway.model.DomainTargetMode
import com.mihomo.gateway.model.IpMode
import com.mihomo.gateway.model.NodeTag
import com.mihomo.gateway.model.ProxyNode
import com.mihomo.gateway.model.RuleKind
import com.mihomo.gateway.model.SubscriptionContribution
import com.mihomo.gateway.model.SubscriptionProfile
import com.mihomo.gateway.ui.components.AppCard
import com.mihomo.gateway.ui.components.BottomMessage
import com.mihomo.gateway.ui.components.EmptyState
import com.mihomo.gateway.ui.components.Metric
import com.mihomo.gateway.ui.components.NoticeCard
import com.mihomo.gateway.ui.components.PolicyCard
import com.mihomo.gateway.ui.components.PolicySummaryHeader
import com.mihomo.gateway.ui.components.SectionCard
import com.mihomo.gateway.ui.components.SegmentedControl
import com.mihomo.gateway.ui.components.SearchBar
import com.mihomo.gateway.ui.components.TrafficChart
import com.mihomo.gateway.ui.connections.ActivityChip
import com.mihomo.gateway.ui.connections.ConnectionRow
import com.mihomo.gateway.ui.connections.HeaderIcon
import com.mihomo.gateway.ui.connections.TopologyGraph
import com.mihomo.gateway.ui.domain.DomainPolicyEditor
import com.mihomo.gateway.ui.icons.GwIcon
import com.mihomo.gateway.ui.policy.DevicePolicySettingsScreen
import com.mihomo.gateway.ui.settings.AboutSection
import com.mihomo.gateway.ui.settings.AppSection
import com.mihomo.gateway.ui.settings.ComponentsSection
import com.mihomo.gateway.ui.settings.DiagnosticsSection
import com.mihomo.gateway.ui.settings.GatewaySection
import com.mihomo.gateway.ui.proxies.GroupChip
import com.mihomo.gateway.ui.proxies.NodeRow
import com.mihomo.gateway.ui.rules.CustomRulesList
import com.mihomo.gateway.ui.subscription.SubscriptionCard
import com.mihomo.gateway.ui.theme.GatewayTheme
import org.junit.Rule
import org.junit.Test

/**
 * Paparazzi 截图测试：覆盖浅色/深色主题与关键组件/设置分区。
 * 通过 `recordPaparazziDebug` 更新基准图，`verifyPaparazziDebug` 校验回归。
 */
class UiScreenshotTest {

    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_5.copy(softButtons = false)
    )

    @Test
    fun overviewCardsLight() {
        paparazzi.snapshot { PreviewFrame(darkTheme = false) { OverviewPreview() } }
    }

    @Test
    fun overviewCardsDark() {
        paparazzi.snapshot { PreviewFrame(darkTheme = true) { OverviewPreview() } }
    }

    @Test
    fun settingsSectionsLight() {
        paparazzi.snapshot { PreviewFrame(darkTheme = false) { SettingsPreview() } }
    }

    @Test
    fun settingsSectionsDark() {
        paparazzi.snapshot { PreviewFrame(darkTheme = true) { SettingsPreview() } }
    }

    @Test
    fun policyCardsLight() {
        paparazzi.snapshot { PreviewFrame(darkTheme = false) { PolicyPreview() } }
    }

    @Test
    fun policyCardsDark() {
        paparazzi.snapshot { PreviewFrame(darkTheme = true) { PolicyPreview() } }
    }

    @Test
    fun policySummaryLight() {
        paparazzi.snapshot { PreviewFrame(darkTheme = false) { PolicySummaryPreview() } }
    }

    @Test
    fun policySummaryDark() {
        paparazzi.snapshot { PreviewFrame(darkTheme = true) { PolicySummaryPreview() } }
    }

    @Test
    fun policySettingsPageLight() {
        paparazzi.snapshot { PageFrame(darkTheme = false) { PolicySettingsPagePreview() } }
    }

    @Test
    fun policySettingsPageDark() {
        paparazzi.snapshot { PageFrame(darkTheme = true) { PolicySettingsPagePreview() } }
    }

    @Test
    fun settingsRunPageLight() {
        paparazzi.snapshot { PageFrame(darkTheme = false) { SettingsRunPagePreview() } }
    }

    @Test
    fun settingsRunPageDark() {
        paparazzi.snapshot { PageFrame(darkTheme = true) { SettingsRunPagePreview() } }
    }

    @Test
    fun settingsAppPageLight() {
        paparazzi.snapshot { PageFrame(darkTheme = false) { SettingsAppPagePreview() } }
    }

    @Test
    fun settingsAppPageDark() {
        paparazzi.snapshot { PageFrame(darkTheme = true) { SettingsAppPagePreview() } }
    }

    @Test
    fun settingsDiagnosticsPageLight() {
        paparazzi.snapshot { PageFrame(darkTheme = false) { SettingsDiagnosticsPagePreview() } }
    }

    @Test
    fun settingsDiagnosticsPageDark() {
        paparazzi.snapshot { PageFrame(darkTheme = true) { SettingsDiagnosticsPagePreview() } }
    }

    @Test
    fun connectionsPageLight() {
        paparazzi.snapshot { PageFrame(darkTheme = false) { ConnectionsPagePreview() } }
    }

    @Test
    fun connectionsPageDark() {
        paparazzi.snapshot { PageFrame(darkTheme = true) { ConnectionsPagePreview() } }
    }

    @Test
    fun domainEditorLight() {
        paparazzi.snapshot { PageFrame(darkTheme = false) { DomainEditorPreview() } }
    }

    @Test
    fun domainEditorDark() {
        paparazzi.snapshot { PageFrame(darkTheme = true) { DomainEditorPreview() } }
    }

    @Test
    fun topologyGraphLight() {
        paparazzi.snapshot { PageFrame(darkTheme = false) { TopologyGraphPreview() } }
    }

    @Test
    fun topologyGraphDark() {
        paparazzi.snapshot { PageFrame(darkTheme = true) { TopologyGraphPreview() } }
    }

    @Test
    fun proxyListLight() {
        paparazzi.snapshot { PreviewFrame(darkTheme = false) { ProxyListPreview() } }
    }

    @Test
    fun proxyListDark() {
        paparazzi.snapshot { PreviewFrame(darkTheme = true) { ProxyListPreview() } }
    }

    @Test
    fun subscriptionCardsLight() {
        paparazzi.snapshot { PreviewFrame(darkTheme = false) { SubscriptionCardsPreview() } }
    }

    @Test
    fun subscriptionCardsDark() {
        paparazzi.snapshot { PreviewFrame(darkTheme = true) { SubscriptionCardsPreview() } }
    }

    @Test
    fun rulesListLight() {
        paparazzi.snapshot { PreviewFrame(darkTheme = false) { RulesListPreview() } }
    }

    @Test
    fun rulesListDark() {
        paparazzi.snapshot { PreviewFrame(darkTheme = true) { RulesListPreview() } }
    }

    @Composable
    private fun PreviewFrame(darkTheme: Boolean, content: @Composable () -> Unit) {
        GatewayTheme(darkTheme = darkTheme) {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = MaterialTheme.colorScheme.background
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    content()
                }
            }
        }
    }

    @Composable
    private fun OverviewPreview() {
        val upColor = MaterialTheme.colorScheme.secondary
        val downColor = MaterialTheme.colorScheme.primary
        SectionCard(title = "运行状态") {
            SegmentedControl(
                options = listOf("规则", "全局", "直连"),
                selectedIndex = 0,
                onSelect = {}
            )
            Metric("连接（活跃/空闲）", "18 / 42", MaterialTheme.colorScheme.onSurface)
            Metric("今日下载", "62.74GB", downColor)
        }
        SectionCard(title = "实时流量") {
            Metric("上传", "15 KB/s", upColor)
            Metric("下载", "1.2 MB/s", downColor)
            TrafficChart(
                upValues = listOf(4000, 9000, 6000, 12000, 8000, 15000, 11000, 18000),
                downValues = listOf(60000, 90000, 75000, 120000, 95000, 160000, 130000, 190000)
            )
        }
        SectionCard(title = "运行统计") {
            Metric("累计上传", "4.88GB", upColor)
            Metric("累计下载", "62.74GB", downColor)
        }
        EmptyState("还没有自定义规则", actionLabel = "添加规则", onAction = {})
        NoticeCard(
            title = "网关未就绪",
            message = "未检测到 Wi-Fi / 热点网关接口；开启热点后会自动重新应用规则",
            actionLabel = "设置",
            onClick = {}
        )
    }

    @Composable
    private fun PageFrame(darkTheme: Boolean, content: @Composable () -> Unit) {
        GatewayTheme(darkTheme = darkTheme) {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = MaterialTheme.colorScheme.background
            ) { content() }
        }
    }

    @Composable
    private fun PolicySettingsPagePreview() {
        DevicePolicySettingsScreen(
            tags = listOf(
                NodeTag(id = "t1", name = "香港", include = listOf("HK", "香港")),
                NodeTag(id = "t2", name = "日本", include = listOf("JP", "日本")),
                NodeTag(id = "b1", name = "剩余流量", builtin = true)
            ),
            templateCount = 2,
            intervalSec = 60,
            ipIntervalSec = 60,
            onBack = {},
            onTags = {},
            onTemplates = {},
            onInterval = {},
            onIpInterval = {},
            onBackup = {}
        )
    }

    @Composable
    private fun SettingsRunPagePreview() {
        Column(Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState())) {
            Text("设置", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(8.dp))
            SearchBar(value = "", onValueChange = {}, placeholder = "搜索设置")
            Spacer(Modifier.height(12.dp))
            SegmentedControl(
                options = listOf("运行", "应用", "诊断"),
                selectedIndex = 0,
                onSelect = {},
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(14.dp))
            GatewaySection(
                settings = AppSettings(
                    ipMode = IpMode.AUTO,
                    blockIpv6 = true,
                    ipv6Gateway = false,
                    directPrivateLan = true,
                    udpProxy = false
                ),
                runtimeMode = "rule",
                gatewayIface = "wlan2",
                ipv6RaBlocked = false,
                enabled = true,
                onIpMode = {},
                onRuntimeMode = {},
                onGatewayIface = {},
                onBlockIpv6 = {},
                onIpv6Gateway = {},
                onDirectPrivateLan = {},
                onUdpProxy = {},
                onUdpProxyAll = {}
            )
            Spacer(Modifier.height(24.dp))
            ComponentsSection(
                coreVersion = "v1.19.35",
                corePrevious = "v1.19.34",
                coreProgress = null,
                geoVersion = "2026-12",
                geoProgress = null,
                geoAutoUpdate = true,
                geoIntervalDays = 7,
                geoLastResult = "成功",
                geoLastVersion = "2026-12",
                busy = false,
                onRollback = {},
                onCheckCore = {},
                onInstallCore = {},
                onGeoHistory = {},
                onGeoAutoUpdate = {},
                onGeoInterval = {},
                onGeoUpdate = {}
            )
        }
    }

    @Composable
    private fun SettingsAppPagePreview() {
        Column(Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState())) {
            Text("设置", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(8.dp))
            SearchBar(value = "", onValueChange = {}, placeholder = "搜索设置")
            Spacer(Modifier.height(12.dp))
            SegmentedControl(
                options = listOf("运行", "应用", "诊断"),
                selectedIndex = 1,
                onSelect = {},
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(14.dp))
            AppSection(
                autoStart = true,
                notificationsGranted = true,
                batteryIgnored = false,
                onAutoStart = {},
                onBackup = {},
                onRestore = {},
                onExportFile = {},
                onImportFile = {},
                onNotifications = {},
                onBattery = {},
                onHelp = {}
            )
            Spacer(Modifier.height(24.dp))
            AboutSection(
                versionName = "2.64.1",
                appUpdate = null,
                appUpdateChecking = false,
                appUpdateError = null,
                onCheckUpdate = {}
            )
        }
    }

    @Composable
    private fun SettingsDiagnosticsPagePreview() {
        Column(Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState())) {
            Text("设置", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(8.dp))
            SearchBar(value = "", onValueChange = {}, placeholder = "搜索设置")
            Spacer(Modifier.height(12.dp))
            SegmentedControl(
                options = listOf("运行", "应用", "诊断"),
                selectedIndex = 2,
                onSelect = {},
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(14.dp))
            DiagnosticsSection(
                health = HealthReport(
                    dns = true,
                    ports = true,
                    proxy = true,
                    ipv6 = true,
                    tproxy = true,
                    dnsDomains = true,
                    rules = true,
                    detail = "全部检查通过"
                ),
                onLogs = {},
                onDiagnostics = {},
                onHealth = {},
                onHistory = {},
                onCleanup = {}
            )
        }
    }

    @Composable
    private fun ConnectionsPagePreview() {
        Column(Modifier.fillMaxSize().padding(16.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("12 条连接", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "上传 1.2 MB   下载 5.4 MB",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                HeaderIcon(GwIcon.Pause, label = "暂停刷新") {}
                HeaderIcon(GwIcon.More, label = "连接管理") {}
            }
            Spacer(Modifier.height(8.dp))
            SegmentedControl(
                options = listOf("列表", "拓扑表", "拓扑图"),
                selectedIndex = 0,
                onSelect = {},
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            SearchBar(
                value = "",
                onValueChange = {},
                placeholder = "搜索域名 / 客户端 IP / 规则"
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActivityChip("全部 12", selected = true) {}
                ActivityChip("活跃 8", selected = false) {}
                ActivityChip("空闲 4", selected = false) {}
            }
            Spacer(Modifier.height(8.dp))
            ConnectionRow(
                conn = ConnectionInfo(
                    id = "c1",
                    host = "example.com",
                    sourceIP = "192.0.2.10",
                    sourcePort = "54321",
                    destinationIP = "203.0.113.10",
                    network = "TCP",
                    rule = "DomainSuffix",
                    rulePayload = "example.com",
                    chains = listOf("自动选择", "东京 01"),
                    upload = 1_200_000,
                    download = 5_400_000,
                    start = 1_700_000_000_000L,
                    policySource = "普通设备"
                ),
                expanded = true,
                onToggle = {},
                onClose = {},
                mac = "AA:BB:CC:DD:EE:FF",
                onQuickRule = { _, _ -> },
                onOpenDevicePolicy = {},
                onMakeDeviceDirect = {},
                nodeLabel = { it },
                nowMillis = 1_700_000_125_000L
            )
        }
    }

    @Composable
    private fun DomainEditorPreview() {
        DomainPolicyEditor(
            initial = DomainPolicy(
                id = "p1",
                name = "Google 服务",
                patterns = listOf(
                    DomainPattern(DomainMatchKind.SUFFIX, "google.com"),
                    DomainPattern(DomainMatchKind.SUFFIX, "gstatic.com")
                ),
                mode = DomainTargetMode.EXISTING,
                existingTarget = "PROXY"
            ),
            isNew = false,
            targets = listOf("DIRECT", "REJECT", "PROXY"),
            targetLabels = mapOf("PROXY" to "主策略组"),
            tags = listOf(NodeTag(id = "t1", name = "香港", include = listOf("HK"))),
            templates = emptyList(),
            matchNodes = { emptyList() },
            onSaveTemplate = { _, _ -> },
            onDeleteTemplate = {},
            busy = false,
            onSave = {},
            onDismiss = {},
            enableBackHandling = false
        )
    }

    @Composable
    private fun TopologyGraphPreview() {
        val connections = listOf(
            ConnectionInfo(
                id = "c1",
                host = "example.com",
                sourceIP = "192.0.2.10",
                sourcePort = "54321",
                destinationIP = "203.0.113.10",
                network = "TCP",
                rule = "DomainSuffix",
                rulePayload = "example.com",
                chains = listOf("东京 01", "自动选择"),
                upload = 1_200_000,
                download = 5_400_000,
                start = 1_700_000_000_000L
            ),
            ConnectionInfo(
                id = "c2",
                host = "example.org",
                sourceIP = "192.0.2.11",
                sourcePort = "54322",
                destinationIP = "203.0.113.11",
                network = "TCP",
                rule = "DomainKeyword",
                rulePayload = "example",
                chains = listOf("新加坡 02", "故障转移"),
                upload = 400_000,
                download = 2_100_000,
                start = 1_700_000_000_000L
            )
        )
        Box(Modifier.fillMaxSize().padding(16.dp)) {
            TopologyGraph(
                connections = connections,
                labelOf = { it }
            )
        }
    }

    @Composable
    private fun SettingsPreview() {
        GatewaySection(
            settings = AppSettings(
                ipMode = IpMode.AUTO,
                blockIpv6 = true,
                ipv6Gateway = false,
                directPrivateLan = true,
                udpProxy = false
            ),
            runtimeMode = "rule",
            gatewayIface = "wlan2",
            ipv6RaBlocked = false,
            enabled = true,
            onIpMode = {},
            onRuntimeMode = {},
            onGatewayIface = {},
            onBlockIpv6 = {},
            onIpv6Gateway = {},
            onDirectPrivateLan = {},
            onUdpProxy = {},
            onUdpProxyAll = {}
        )
        DiagnosticsSection(
            health = HealthReport(
                dns = true,
                ports = true,
                proxy = true,
                ipv6 = true,
                tproxy = true,
                dnsDomains = true,
                rules = true,
                detail = "组件级检查正常"
            ),
            onLogs = {},
            onDiagnostics = {},
            onHealth = {},
            onHistory = {},
            onCleanup = {}
        )
        AboutSection(
            versionName = "2.63.3",
            appUpdate = null,
            appUpdateChecking = false,
            appUpdateError = null,
            onCheckUpdate = {}
        )
    }

    @Composable
    private fun PolicyPreview() {
        PolicyCard(
            title = "客厅电视",
            subtitle = "香港（12）→ 无回落（0）",
            detail = "设备 192.0.2.10 · 规则模式 · 已应用",
            enabled = true,
            onToggle = {},
            onClick = {},
            badge = "主力设备"
        )
        PolicyCard(
            title = "旧设备",
            subtitle = "日本（3）→ 新加坡（5）",
            detail = "设备离线，保留现有策略",
            enabled = false,
            onToggle = {},
            onClick = {},
            warning = "引用的标签已被删除"
        )
        BottomMessage(message = "已应用 2 条自定义规则", onDismiss = {})
    }

    @Composable
    private fun ProxyListPreview() {
        val nodes = listOf(
            ProxyNode(
                name = "东京 01",
                type = "Vless",
                displayName = "东京 01 · 主订阅",
                sourceSubscription = "主订阅"
            ),
            ProxyNode(
                name = "新加坡 02",
                type = "Trojan",
                delay = 180,
                displayName = "新加坡 02 · 备用订阅",
                sourceSubscription = "备用订阅"
            )
        )
        SegmentedControl(
            options = listOf("代理", "订阅"),
            selectedIndex = 0,
            onSelect = {},
            modifier = Modifier.fillMaxWidth()
        )
        AppCard(
            contentPadding = androidx.compose.foundation.layout.PaddingValues(14.dp)
        ) {
            Text("当前策略组：自动选择", style = MaterialTheme.typography.bodyMedium)
            Text(
                "当前节点：东京 01 · 主订阅",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GroupChip(name = "自动选择", typeLabel = "自动测速", selected = true, onClick = {})
            GroupChip(name = "故障转移", typeLabel = "故障转移", selected = false, onClick = {})
        }
        NodeRow(
            node = nodes[0],
            selected = true,
            delay = 86,
            testing = false,
            failed = false,
            canSelect = true,
            favorite = true,
            onFavorite = {},
            onTest = {},
            onClick = {}
        )
        NodeRow(
            node = nodes[1],
            selected = false,
            delay = null,
            testing = true,
            failed = false,
            canSelect = true,
            favorite = false,
            onFavorite = {},
            onTest = {},
            onClick = {}
        )
        NodeRow(
            node = nodes[1].copy(name = "不可用节点", displayName = "不可用节点"),
            selected = false,
            delay = null,
            testing = false,
            failed = true,
            canSelect = false,
            favorite = false,
            onFavorite = {},
            onTest = {},
            onClick = {}
        )
    }

    @Composable
    private fun SubscriptionCardsPreview() {
        SubscriptionCard(
            item = SubscriptionProfile(
                id = "s1",
                name = "主订阅",
                url = "https://example.com/sub?token=secret",
                nodeCount = 42,
                autoUpdateMinutes = 60,
                lastUpdateAt = 0L
            ),
            active = true,
            fallback = false,
            nodeCount = 42,
            canMoveUp = false,
            canMoveDown = true,
            contribution = SubscriptionContribution(localNodes = 30, providerNodes = 12, referencedBranches = 2),
            busy = false,
            switching = false,
            onUpdate = {},
            onRefreshProviders = {},
            onSetTemplate = {},
            onToggleNodeSource = {},
            onToggleFallback = {},
            onMoveUp = {},
            onMoveDown = {},
            onEdit = {},
            onDelete = {}
        )
        SubscriptionCard(
            item = SubscriptionProfile(
                id = "s2",
                name = "备用订阅",
                url = "https://example.com/backup",
                nodeCount = 18,
                autoUpdateMinutes = 0,
                lastUpdateAt = 0L,
                enabledAsNodeSource = false,
                providerError = "HTTP 503"
            ),
            active = false,
            fallback = true,
            nodeCount = 18,
            canMoveUp = true,
            canMoveDown = false,
            contribution = SubscriptionContribution(localNodes = 18, providerNodes = 0, referencedBranches = 1),
            busy = false,
            switching = false,
            onUpdate = {},
            onRefreshProviders = {},
            onSetTemplate = {},
            onToggleNodeSource = {},
            onToggleFallback = {},
            onMoveUp = {},
            onMoveDown = {},
            onEdit = {},
            onDelete = {}
        )
    }

    @Composable
    private fun RulesListPreview() {
        Box(Modifier.fillMaxWidth().height(320.dp)) {
            CustomRulesList(
                rules = listOf(
                    CustomRule(
                        id = "r1",
                        kind = RuleKind.DOMAIN_SUFFIX,
                        value = "example.com",
                        target = "PROXY",
                        enabled = true
                    ),
                    CustomRule(
                        id = "r2",
                        kind = RuleKind.IP_CIDR,
                        value = "198.18.0.0/16",
                        target = "DIRECT",
                        enabled = false,
                        noResolve = true
                    )
                ),
                conflicts = emptySet(),
                targetLabels = mapOf("PROXY" to "主策略 · 自动测速"),
                onToggle = { _, _ -> },
                onMove = { _, _ -> },
                onDelete = {},
                onEdit = {},
                onAdd = {}
            )
        }
    }

    @Composable
    private fun PolicySummaryPreview() {
        PolicySummaryHeader(
            totalLabel = "3 条策略",
            enabledLabel = "2 条启用",
            subtitle = "按设备 MAC 选择节点标签",
            trailing = {
                Text("＋", style = MaterialTheme.typography.titleMedium)
            }
        )
        PolicySummaryHeader(
            totalLabel = "5 条策略",
            enabledLabel = "4 条启用",
            subtitle = "按域名选择节点/条件，仅普通设备生效",
            trailing = {
                Text("＋", style = MaterialTheme.typography.titleMedium)
            }
        )
    }
}
