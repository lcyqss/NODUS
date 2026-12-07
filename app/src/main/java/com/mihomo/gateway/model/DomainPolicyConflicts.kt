package com.mihomo.gateway.model

/**
 * 域名策略之间的重叠检测。
 * 只做提示，不阻止保存；实际匹配顺序由策略列表顺序决定。
 */
object DomainPolicyConflicts {

    private val hiddenKinds = setOf(
        DomainMatchKind.DOMAIN,
        DomainMatchKind.SUFFIX,
        DomainMatchKind.KEYWORD
    )

    fun find(policies: List<DomainPolicy>): List<String> {
        val enabled = policies.filter { it.enabled }
        val messages = linkedSetOf<String>()

        enabled.forEach { policy ->
            policy.patterns
                .groupBy { it.kind.wire to it.value.trim().trimStart('.').lowercase() }
                .filterValues { it.size > 1 }
                .values.forEach { list ->
                    messages += "${policy.displayName}：同一策略内重复域名 ${list.first().value}"
                }
        }

        enabled.forEachIndexed { i, a ->
            enabled.drop(i + 1).forEach { b ->
                a.patterns.forEach { pa ->
                    if (pa.kind !in hiddenKinds) return@forEach
                    b.patterns.forEach { pb ->
                        if (pb.kind !in hiddenKinds) return@forEach
                        val reason = overlap(pa, pb)
                        if (reason != null) {
                            messages += "${a.displayName} ↔ ${b.displayName}：$reason"
                        }
                    }
                }
            }
        }
        return messages.toList()
    }

    private fun overlap(a: DomainPattern, b: DomainPattern): String? {
        val av = a.value.trim().trimStart('.').lowercase()
        val bv = b.value.trim().trimStart('.').lowercase()
        if (av.isBlank() || bv.isBlank()) return null

        if (a.kind == b.kind && av == bv) {
            return "重复域名 $av"
        }

        if (a.kind == DomainMatchKind.KEYWORD && b.value.contains(av, true)) {
            return "关键字 $av 已覆盖 ${b.value}"
        }
        if (b.kind == DomainMatchKind.KEYWORD && a.value.contains(bv, true)) {
            return "关键字 $bv 已覆盖 ${a.value}"
        }

        if (a.kind == DomainMatchKind.SUFFIX && covers(av, bv)) {
            return "后缀 $av 已覆盖 ${b.value}"
        }
        if (b.kind == DomainMatchKind.SUFFIX && covers(bv, av)) {
            return "后缀 $bv 已覆盖 ${a.value}"
        }

        return null
    }

    private fun covers(suffix: String, value: String): Boolean =
        value == suffix || value.endsWith(".$suffix")
}
