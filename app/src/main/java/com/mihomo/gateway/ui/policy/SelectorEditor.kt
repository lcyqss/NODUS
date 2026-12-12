package com.mihomo.gateway.ui.policy

import androidx.compose.runtime.Composable
import com.mihomo.gateway.data.catalog.NodeInfo
import com.mihomo.gateway.model.ConditionTemplate
import com.mihomo.gateway.model.NodeTag
import com.mihomo.gateway.model.TagExpr

/**
 * 设备策略/域名策略共用的“优先条件 + 回落条件”编辑区。
 */
@Composable
fun SelectorEditor(
    primary: TagExpr?,
    fallback: TagExpr?,
    tags: List<NodeTag>,
    templates: List<ConditionTemplate> = emptyList(),
    matchCount: (TagExpr?) -> Int,
    matchNodes: (TagExpr?) -> List<NodeInfo>,
    onPrimaryChange: (TagExpr?) -> Unit,
    onFallbackChange: (TagExpr?) -> Unit,
    onPrimaryInvalid: (Boolean) -> Unit = {},
    onFallbackInvalid: (Boolean) -> Unit = {},
    onSaveTemplate: (String, TagExpr) -> Unit = { _, _ -> },
    onDeleteTemplate: (String) -> Unit = {}
) {
    ConditionSection(
        title = "优先条件",
        initial = primary,
        tags = tags,
        matchCount = matchCount,
        matchNodes = matchNodes,
        templates = templates,
        onSaveTemplate = onSaveTemplate,
        onDeleteTemplate = onDeleteTemplate,
        onExprChange = onPrimaryChange,
        onInvalidChange = onPrimaryInvalid
    )
    ConditionSection(
        title = "回落条件",
        initial = fallback,
        tags = tags,
        matchCount = matchCount,
        matchNodes = matchNodes,
        templates = templates,
        onSaveTemplate = onSaveTemplate,
        onDeleteTemplate = onDeleteTemplate,
        onExprChange = onFallbackChange,
        onInvalidChange = onFallbackInvalid
    )
}
