package com.mihomo.gateway.ui.policy

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.mihomo.gateway.ui.components.BottomMessage
import com.mihomo.gateway.ui.components.dismissMessageOnAnyTouch

/**
 * 分流页的共享策略设置：节点标签、条件模板、调度间隔与策略备份。
 * 从分流顶层进入，避免把共享资源藏在设备策略页面内部。
 */
@Composable
fun PolicySettingsPage(
    vm: DevicePolicyViewModel,
    onBack: () -> Unit
) {
    val tags by vm.tags.collectAsState()
    val templates by vm.templates.collectAsState()
    val intervalSec by vm.intervalSec.collectAsState()
    val ipIntervalSec by vm.ipIntervalSec.collectAsState()
    val message by vm.message.collectAsState()

    var showTags by rememberSaveable { mutableStateOf(false) }
    var showTemplates by rememberSaveable { mutableStateOf(false) }
    var showBackup by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(Unit) { vm.refresh() }

    BackHandler(enabled = showTags) { showTags = false }
    BackHandler(enabled = !showTags && showTemplates) { showTemplates = false }
    BackHandler(enabled = !showTags && !showTemplates) { onBack() }

    Box(Modifier.fillMaxSize().dismissMessageOnAnyTouch { vm.clearMessage() }) {
        when {
            showTags -> NodeTagManagerScreen(
                onBack = { showTags = false },
                vm = vm
            )

            showTemplates -> ConditionTemplateScreen(
                onBack = { showTemplates = false },
                vm = vm
            )

            else -> {
                DevicePolicySettingsScreen(
                    tags = tags,
                    templateCount = templates.size,
                    intervalSec = intervalSec,
                    ipIntervalSec = ipIntervalSec,
                    onBack = onBack,
                    onTags = { showTags = true },
                    onTemplates = { showTemplates = true },
                    onInterval = vm::setInterval,
                    onIpInterval = vm::setIpInterval,
                    onBackup = {
                        showBackup = true
                        vm.exportBackup()
                    }
                )
                if (showBackup) {
                    BackupDialog(vm = vm, onDismiss = { showBackup = false })
                }
            }
        }
        BottomMessage(
            message = message,
            onDismiss = vm::clearMessage,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 88.dp)
        )
    }
}
