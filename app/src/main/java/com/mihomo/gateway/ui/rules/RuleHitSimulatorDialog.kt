package com.mihomo.gateway.ui.rules

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mihomo.gateway.data.policy.PolicyPathResult
import com.mihomo.gateway.data.policy.PolicySource
import com.mihomo.gateway.data.policy.PolicySourceKind
import com.mihomo.gateway.model.displayRuleType
import com.mihomo.gateway.ui.theme.warningColor
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 模拟域名或 IP 的完整策略路径：
 * 设备策略（直连 / 全局 / 规则）→ 域名策略 → 最终规则命中 → 实际去向。
 */
@Composable
internal fun RuleHitSimulatorDialog(
    ruleCount: Int,
    onSimulate: suspend (String, String, String) -> PolicyPathResult,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    var clientIp by remember { mutableStateOf("") }
    var clientMac by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<PolicyPathResult?>(null) }
    var simulating by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val scrollState = rememberScrollState()

    // 结果追加在表单下方；出现后自动滚动到底部，确保「最终去向」立即可见
    LaunchedEffect(result) {
        if (result != null) {
            delay(120)
            scrollState.animateScrollTo(scrollState.maxValue)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("规则命中测试") },
        text = {
            Column(
                Modifier
                    .heightIn(max = 480.dp)
                    .verticalScroll(scrollState),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    if (ruleCount > 0) {
                        "按当前已加载的 $ruleCount 条最终规则与本地设备/域名策略模拟完整路径；规则支持 DOMAIN / DOMAIN-SUFFIX / DOMAIN-KEYWORD / IP-CIDR / SRC-IP-CIDR / MATCH。"
                    } else {
                        "当前规则尚未加载，规则匹配部分无法模拟；设备直连/全局策略与域名策略仍可判断。"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = query,
                    onValueChange = {
                        query = it
                        result = null
                    },
                    label = { Text("域名或 IP") },
                    placeholder = { Text("例如 www.google.com 或 1.1.1.1") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = clientIp,
                    onValueChange = {
                        clientIp = it
                        result = null
                    },
                    label = { Text("客户端 IP（可选，用于 SRC-IP-CIDR）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = clientMac,
                    onValueChange = {
                        clientMac = it
                        result = null
                    },
                    label = { Text("客户端 MAC（可选，用于匹配设备策略）") },
                    placeholder = { Text("留空时尝试由客户端 IP 解析") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedButton(
                    onClick = {
                        if (simulating) return@OutlinedButton
                        simulating = true
                        scope.launch {
                            result = runCatching { onSimulate(query, clientIp, clientMac) }
                                .getOrElse { error ->
                                    PolicyPathResult(
                                        source = PolicySource(PolicySourceKind.ORDINARY),
                                        steps = listOf("模拟失败：${error.message ?: error::class.java.simpleName}"),
                                        effectiveTarget = ""
                                    )
                                }
                            simulating = false
                        }
                    },
                    enabled = query.isNotBlank() && !simulating,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (simulating) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Text("测试命中")
                    }
                }
                result?.let { hit -> SimulationResult(hit) }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        }
    )
}

@Composable
private fun SimulationResult(hit: PolicyPathResult) {
    HorizontalDivider()
    Text(
        "策略来源：${hit.source.label}",
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.Medium
    )
    if (hit.steps.isNotEmpty()) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            hit.steps.forEach { step ->
                Text(
                    "· $step",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
    if (hit.matchedPattern.isNotBlank()) {
        Text(
            "命中模式：${hit.matchedPattern}",
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace
        )
    }
    if (hit.rulesEvaluated) {
        val matched = hit.matchedRule
        if (matched != null) {
            Text(
                "命中第 ${hit.matchedIndex + 1} 条规则",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                "${displayRuleType(matched.type)},${matched.payload},${matched.proxy}",
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace
            )
        } else {
            Text(
                if (hit.skipped.isNotEmpty()) {
                    "未命中可确定模拟的规则；前面有无法本地精确模拟的规则，实际可能被其命中。"
                } else {
                    "未命中可确定模拟的规则，将交给后续规则或最终兜底策略。"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (hit.skipped.isNotEmpty() && matched != null) {
            Spacer(Modifier.height(2.dp))
            Text(
                "前面有 ${hit.skipped.size} 条规则无法在本地精确模拟（如 GEOIP / RULE-SET / 逻辑规则），结果可能受影响。",
                style = MaterialTheme.typography.bodySmall,
                color = warningColor()
            )
        }
        if (hit.skipped.isNotEmpty() && matched == null) {
            Text(
                "已跳过 ${hit.skipped.size} 条无法本地精确模拟的规则。",
                style = MaterialTheme.typography.bodySmall,
                color = warningColor()
            )
        }
    }
    if (hit.effectiveTarget.isNotBlank()) {
        Text(
            "最终去向：${hit.effectiveTarget}",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium
        )
    }
}
