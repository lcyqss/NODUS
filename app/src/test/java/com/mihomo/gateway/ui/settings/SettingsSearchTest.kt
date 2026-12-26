package com.mihomo.gateway.ui.settings

import com.mihomo.gateway.model.AppSettings
import com.mihomo.gateway.model.IpMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsSearchTest {

    private fun state(
        settings: AppSettings = AppSettings(),
        runtimeMode: String = "rule",
        gatewayIface: String = "",
        corePrevious: String = "",
        notificationsGranted: Boolean = false,
        batteryIgnored: Boolean = false
    ) = SettingsSearchState(
        settings = settings,
        runtimeMode = runtimeMode,
        gatewayIface = gatewayIface,
        corePrevious = corePrevious,
        notificationsGranted = notificationsGranted,
        batteryIgnored = batteryIgnored
    )

    @Test
    fun `entries have unique ids and sensitive backup opens confirmation dialog`() {
        val entries = SettingsSearch.entries(state())
        assertEquals(entries.size, entries.map { it.id }.toSet().size)

        val share = entries.first { it.title == "备份配置" }
        assertEquals(
            SettingsSearchCommand.Open(SettingsDialog.BACKUP_SHARE),
            share.command
        )
        val export = entries.first { it.title == "导出备份文件" }
        assertEquals(
            SettingsSearchCommand.Open(SettingsDialog.BACKUP_EXPORT),
            export.command
        )
        val restore = entries.first { it.title == "恢复配置" }
        assertEquals(SettingsSearchCommand.Open(SettingsDialog.RESTORE), restore.command)
    }

    @Test
    fun `subtitles reflect current settings state`() {
        val on = SettingsSearch.entries(
            state(
                settings = AppSettings(
                    ipMode = IpMode.V6,
                    blockIpv6 = true,
                    ipv6Gateway = true,
                    directPrivateLan = true,
                    udpProxy = true,
                    udpProxyAll = true,
                    geoAutoUpdate = true,
                    geoUpdateIntervalDays = 30,
                    autoStart = true
                ),
                runtimeMode = "global",
                gatewayIface = "wlan0",
                corePrevious = "v1.2.3",
                notificationsGranted = true,
                batteryIgnored = true
            )
        )
        fun subtitle(title: String) = on.first { it.title == title }.subtitle

        assertTrue(subtitle("节点地址族").contains(IpMode.V6.label))
        assertTrue(subtitle("运行模式").contains("全局"))
        assertTrue(subtitle("网关接口").contains("wlan0"))
        assertEquals("当前：开", subtitle("IPv6 拦截"))
        assertEquals("当前：开", subtitle("内网直连"))
        assertEquals("当前：每 30 天", subtitle("Geo 更新间隔"))
        assertEquals("当前：已开启", subtitle("通知权限"))
        assertEquals("当前：已加入", subtitle("电池优化白名单"))
        assertTrue(subtitle("回退上一内核").contains("v1.2.3"))

        val off = SettingsSearch.entries(
            state(
                settings = AppSettings(udpProxy = false, ipv6Gateway = false),
                notificationsGranted = false,
                batteryIgnored = false
            )
        )
        fun offSubtitle(title: String) = off.first { it.title == title }.subtitle
        assertEquals("当前：关", offSubtitle("局域网 IPv6 代理"))
        assertEquals("当前：未授权", offSubtitle("通知权限"))
        assertEquals("当前：未设置", offSubtitle("电池优化白名单"))
        assertTrue(offSubtitle("回退上一内核").contains("无"))
    }

    @Test
    fun `filter matches title subtitle keywords case-insensitively`() {
        val entries = SettingsSearch.entries(state())

        assertTrue(SettingsSearch.filter(entries, "   ").isEmpty())
        assertEquals(
            listOf("udp_proxy"),
            SettingsSearch.filter(entries, "QUIC").map { it.id }
        )
        assertEquals(
            listOf("core_check_update", "app_update"),
            SettingsSearch.filter(entries, "release").map { it.id }
        )
        assertEquals(
            listOf("backup_share"),
            SettingsSearch.filter(entries, "分享").map { it.id }
        )
        assertTrue(SettingsSearch.filter(entries, "不存在的设置项").isEmpty())
    }

    @Test
    fun `search categories cover all entries`() {
        val entries = SettingsSearch.entries(state())
        assertEquals(entries.size, entries.count { SettingsSearch.categoryOf(it).isNotBlank() })
        assertEquals("运行", SettingsSearch.categoryOf(entries.first { it.id == "ip_mode" }))
        assertEquals("应用", SettingsSearch.categoryOf(entries.first { it.id == "restore" }))
        assertEquals("诊断", SettingsSearch.categoryOf(entries.first { it.id == "update_history" }))
        assertEquals("诊断", SettingsSearch.categoryOf(entries.first { it.id == "logs" }))
    }

    @Test
    fun `toggles and quick actions map to expected commands`() {
        val entries = SettingsSearch.entries(state()).associateBy { it.title }
        assertEquals(
            SettingsSearchCommand.Toggle(SettingsToggle.IPV6_BLOCK),
            entries.getValue("IPv6 拦截").command
        )
        assertEquals(
            SettingsSearchCommand.Toggle(SettingsToggle.UDP_PROXY_ALL),
            entries.getValue("UDP 全量代理（实验）").command
        )
        assertEquals(
            SettingsSearchCommand.Quick(SettingsQuickAction.IMPORT_BACKUP_FILE),
            entries.getValue("从文件恢复").command
        )
        assertEquals(
            SettingsSearchCommand.Open(SettingsDialog.HEALTH),
            entries.getValue("运行健康").command
        )
    }
}
