package com.mihomo.gateway.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.mihomo.gateway.core.HealthReport
import com.mihomo.gateway.model.AppSettings
import com.mihomo.gateway.model.IpMode
import com.mihomo.gateway.ui.components.BottomMessage
import com.mihomo.gateway.ui.components.EmptyState
import com.mihomo.gateway.ui.components.Metric
import com.mihomo.gateway.ui.components.PolicyCard
import com.mihomo.gateway.ui.components.SectionCard
import com.mihomo.gateway.ui.components.SegmentedControl
import com.mihomo.gateway.ui.components.TrafficChart
import com.mihomo.gateway.ui.settings.AboutSection
import com.mihomo.gateway.ui.settings.DiagnosticsSection
import com.mihomo.gateway.ui.settings.GatewaySection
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
            onHealth = {}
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
            detail = "设备 10.236.99.136 · 规则模式 · 已应用",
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
}
