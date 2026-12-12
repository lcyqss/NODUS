package com.mihomo.gateway.data.store

import android.content.Context
import java.io.File

/**
 * 上一次成功写入 config 的自定义规则快照。
 *
 * 用于结构化删除旧规则，替代 config.yaml 里的 # >>> custom rules 标记。
 */
class RuleSnapshotStore(
    context: Context,
    fileName: String = "applied_custom_rules.txt"
) {

    private val file = File(context.filesDir, fileName)

    fun read(): List<String> = runCatching {
        if (!file.exists()) emptyList()
        else file.readLines().map { it.trim() }.filter { it.isNotBlank() }
    }.getOrDefault(emptyList())

    fun write(lines: List<String>): Result<Unit> = runCatching {
        file.writeText(lines.joinToString("\n"))
    }
}
