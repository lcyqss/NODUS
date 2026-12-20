package com.mihomo.gateway.service

import android.content.Intent
import android.graphics.drawable.Icon
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.mihomo.gateway.di.AppContainer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class GatewayTileService : TileService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var watchJob: kotlinx.coroutines.Job? = null

    override fun onStartListening() {
        super.onStartListening()
        updateTile()
        if (watchJob == null) {
            watchJob = scope.launch {
                AppContainer.gateway.state.collect {
                    withContext(Dispatchers.Main) { updateTile() }
                }
            }
        }
        // 进程可能是被磁贴拉起的新进程，先同步真实运行状态
        scope.launch {
            runCatching { AppContainer.gateway.refresh() }
            withContext(Dispatchers.Main) { updateTile() }
        }
    }

    override fun onStopListening() {
        watchJob?.cancel()
        watchJob = null
        super.onStopListening()
    }

    override fun onClick() {
        super.onClick()
        scope.launch {
            runCatching { AppContainer.gateway.refresh() }
            val running = AppContainer.gateway.state.value.running
            withContext(Dispatchers.Main) {
                // 统一走前台服务入口，保证通知/事件循环/desiredRunning 一致
                val action = if (running) GatewayService.ACTION_STOP else GatewayService.ACTION_START
                startForegroundService(
                    Intent(this@GatewayTileService, GatewayService::class.java).setAction(action)
                )
            }
        }
    }

    private fun updateTile() {
        val tile = qsTile ?: return
        tile.state = if (AppContainer.gateway.state.value.running) {
            Tile.STATE_ACTIVE
        } else {
            Tile.STATE_INACTIVE
        }
        tile.label = "NODUS"
        tile.icon = Icon.createWithResource(this, android.R.drawable.stat_sys_upload_done)
        tile.updateTile()
    }
}
