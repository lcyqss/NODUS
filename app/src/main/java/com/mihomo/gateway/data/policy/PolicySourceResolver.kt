package com.mihomo.gateway.data.policy

import com.mihomo.gateway.model.DevicePolicy
import com.mihomo.gateway.model.DeviceRoutingMode
import com.mihomo.gateway.model.DomainPolicy
import com.mihomo.gateway.model.matchesHost

/** 连接实际走到的策略来源类型。 */
enum class PolicySourceKind(val label: String) {
    ORDINARY("普通设备"),
    DEVICE_DIRECT("设备直连"),
    DEVICE_POLICY("设备策略"),
    DOMAIN_POLICY("域名策略")
}

data class PolicySource(
    val kind: PolicySourceKind,
    val policyName: String = ""
) {
    val label: String
        get() = if (policyName.isBlank()) kind.label else "${kind.label} · $policyName"

    override fun toString(): String = label
}

/**
 * 为连接推断其经过的策略来源，与配置编译时的优先级保持一致：
 * 设备策略（直连 / 规则）优先；未绑定设备策略的普通设备再匹配域名策略；否则为普通设备。
 */
object PolicySourceResolver {

    fun resolve(
        host: String,
        mac: String,
        devicePolicies: List<DevicePolicy>,
        domainPolicies: List<DomainPolicy>
    ): PolicySource {
        val cleanMac = mac.trim().lowercase()
        val device = if (cleanMac.isNotEmpty()) {
            devicePolicies.firstOrNull {
                it.enabled && it.mac.trim().lowercase() == cleanMac
            }
        } else {
            null
        }
        if (device != null) {
            val kind = if (device.mode == DeviceRoutingMode.DIRECT) {
                PolicySourceKind.DEVICE_DIRECT
            } else {
                PolicySourceKind.DEVICE_POLICY
            }
            return PolicySource(kind, device.label.trim())
        }
        val domain = domainPolicies.sortedBy { it.order }.firstOrNull { it.enabled && it.matchesHost(host) }
        if (domain != null) {
            return PolicySource(PolicySourceKind.DOMAIN_POLICY, domain.displayName)
        }
        return PolicySource(PolicySourceKind.ORDINARY)
    }
}
