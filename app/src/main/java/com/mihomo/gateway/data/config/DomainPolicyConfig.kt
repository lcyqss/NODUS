package com.mihomo.gateway.data.config

import com.mihomo.gateway.data.repo.RuleRepository

/**
 * 域名策略在 config.yaml 中的文本块：
 * - 一条 SUB-RULE 规则（普通设备入口）
 * - 生成的目标组
 * - sub-rules 下的 domain_policy 规则集
 *
 * 设备策略生成 devrule 时会对 SUB-RULE 返回 null，
 * 因此这些规则不会进入策略设备的子规则。
 */
object DomainPolicyConfig {

    const val RULE_START = "# >>> domain policy rule"
    const val RULE_END = "# <<< domain policy rule"
    const val GROUP_START = "# >>> domain policy groups"
    const val GROUP_END = "# <<< domain policy groups"
    const val SUB_START = "# >>> domain policy sub rules"
    const val SUB_END = "# <<< domain policy sub rules"
    const val SUB_NAME = "domain_policy"
    const val RULE_LINE =
        "SUB-RULE,(OR,((NETWORK,TCP),(NETWORK,UDP))),$SUB_NAME"

    fun strip(text: String): String =
        stripBlock(
            stripBlock(stripBlock(text, GROUP_START, GROUP_END), RULE_START, RULE_END),
            SUB_START,
            SUB_END
        )

    fun injectRule(text: String): String {
        val lines = text.lines().toMutableList()
        val rulesIndex = lines.indexOfFirst { it.trimEnd() == "rules:" }
        if (rulesIndex < 0) {
            return (lines + listOf(
                "rules:",
                "  $RULE_START",
                "  - $RULE_LINE",
                "  $RULE_END"
            )).joinToString("\n")
        }
        // 放在设备策略规则块之后、自定义规则之前
        val deviceEnd = lines.indexOfFirst { it.trim() == DevicePolicyConfig.RULE_END }
        val insertAt = if (deviceEnd >= 0) deviceEnd + 1 else rulesIndex + 1
        val indent = lines.drop(insertAt)
            .firstOrNull { it.startsWith(" ") && it.trimStart().startsWith("- ") }
            ?.takeWhile { it == ' ' }
            ?: "  "
        val block = listOf(
            "$indent$RULE_START",
            "$indent- $RULE_LINE",
            "$indent$RULE_END"
        )
        lines.addAll(insertAt, block)
        return lines.joinToString("\n")
    }

    fun injectGroups(text: String, groupLines: List<String>): String {
        val lines = text.lines().toMutableList()
        val index = lines.indexOfFirst { it.trimEnd() == "proxy-groups:" }
        if (groupLines.isEmpty()) return text
        if (index < 0) {
            val block = buildList {
                add("proxy-groups:")
                add("  $GROUP_START")
                groupLines.forEach { add("  $it") }
                add("  $GROUP_END")
            }
            return (lines + block).joinToString("\n")
        }
        var end = index + 1
        while (end < lines.size) {
            val line = lines[end]
            if (line.isNotBlank() && !line.startsWith(" ") && !line.startsWith("#")) break
            end++
        }
        val indent = blockIndent(lines, index + 1, end)
        val block = buildList {
            add("$indent$GROUP_START")
            groupLines.forEach { add("$indent$it") }
            add("$indent$GROUP_END")
        }
        lines.addAll(end, block)
        return lines.joinToString("\n")
    }

    fun injectSubRules(text: String, rules: List<String>): String {
        if (rules.isEmpty()) return text
        val lines = text.lines().toMutableList()
        val index = lines.indexOfFirst { it.trimEnd() == "sub-rules:" }
        if (index < 0) {
            val block = buildList {
                add(SUB_START)
                add("sub-rules:")
                add("  $SUB_NAME:")
                rules.forEach { add("    - '${it.replace("'", "''")}'") }
                add(SUB_END)
            }
            return (lines + block).joinToString("\n")
        }
        var end = index + 1
        while (end < lines.size) {
            val line = lines[end]
            if (line.isNotBlank() && !line.startsWith(" ") && !line.startsWith("#")) break
            end++
        }
        val indent = blockIndent(lines, index + 1, end).ifBlank { "  " }
        val block = buildList {
            add("$indent$SUB_START")
            add("$indent$SUB_NAME:")
            rules.forEach { add("$indent  - '${it.replace("'", "''")}'") }
            add("$indent$SUB_END")
        }
        lines.addAll(end, block)
        return lines.joinToString("\n")
    }

    private fun blockIndent(lines: List<String>, from: Int, to: Int): String {
        for (i in from until minOf(to, lines.size)) {
            val line = lines[i]
            if (line.isNotBlank() && line.trimStart().startsWith("- ")) {
                return line.takeWhile { it == ' ' }
            }
            if (line.isNotBlank() && line.trimStart().endsWith(":") &&
                line.startsWith(" ") && !line.trimStart().startsWith("#")
            ) {
                return line.takeWhile { it == ' ' }
            }
        }
        return "  "
    }

    private fun stripBlock(text: String, start: String, end: String): String {
        var skipping = false
        return text.lineSequence().filterNot { line ->
            val trimmed = line.trim()
            when {
                trimmed == start -> {
                    skipping = true
                    true
                }
                trimmed == end -> {
                    skipping = false
                    true
                }
                skipping -> true
                else -> false
            }
        }.joinToString("\n")
    }
}
