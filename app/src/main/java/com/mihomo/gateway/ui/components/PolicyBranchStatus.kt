package com.mihomo.gateway.ui.components

import com.mihomo.gateway.data.store.BranchSnapshot
import com.mihomo.gateway.data.store.BranchSnapshotText

/** 策略枝干快照/冷却状态摘要，供设备策略与域名策略页面共用。 */
fun branchStatusSummary(
    status: BranchSnapshot,
    now: Long = System.currentTimeMillis()
): String = BranchSnapshotText.summary(status, now)

fun branchCooldownRemaining(status: BranchSnapshot?, now: Long = System.currentTimeMillis()): Long =
    status?.cooldownUntil?.minus(now)?.coerceAtLeast(0L) ?: 0L
