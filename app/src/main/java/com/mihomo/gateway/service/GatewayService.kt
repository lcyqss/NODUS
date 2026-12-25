package com.mihomo.gateway.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.os.IBinder
import android.util.Log
import com.mihomo.gateway.MainActivity
import com.mihomo.gateway.core.GatewayEvents
import com.mihomo.gateway.data.store.HealthHistoryRecord
import com.mihomo.gateway.data.store.UpdateHistoryRecord
import com.mihomo.gateway.di.AppContainer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class GatewayService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var events: GatewayEvents? = null
    private var auxiliaryLoopsStarted = false
    private var startedOnce = false

    @Volatile
    private var startupCompleted = false
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    override fun onCreate() {
        super.onCreate()
        val channel = NotificationChannel(CHANNEL, "NODUS 网关", NotificationManager.IMPORTANCE_LOW)
        channel.description = "root 透明代理网关常驻通知"
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        registerNetworkHealthCheck()
    }

    /** 网络恢复/切换后自动刷新健康状态，避免首页停留在旧结果上。 */
    private fun registerNetworkHealthCheck() {
        if (networkCallback != null) return
        val manager = getSystemService(ConnectivityManager::class.java) ?: return
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                scope.launch {
                    delay(2_000L)
                    if (startupCompleted && AppContainer.gateway.state.value.running) {
                        runCatching { updateHealthCheck() }
                            .onFailure { Log.w(TAG, "network health check: ${it.message}") }
                    }
                }
            }
        }
        runCatching {
            manager.registerDefaultNetworkCallback(callback)
            networkCallback = callback
        }.onFailure { Log.w(TAG, "register network callback: ${it.message}") }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            // 先立刻进入前台，避免 startForegroundService 5 秒超时
            startForeground(NOTIFICATION_ID, buildNotification("正在停止网关…", true))
            scope.launch {
                // 先落盘 desiredRunning，避免停止过程中进程被杀后服务重启又把网关拉起来
                AppContainer.settings.update { it.copy(desiredRunning = false) }
                AppContainer.gateway.stop()
                withMain {
                    startForeground(NOTIFICATION_ID, buildNotification("网关已停止，服务待命", false))
                }
            }
            return START_STICKY
        }

        if (intent?.action == ACTION_START) {
            startForeground(NOTIFICATION_ID, buildNotification("正在启动网关…", true))
            scope.launch {
                AppContainer.settings.update { it.copy(desiredRunning = true) }
                val started = AppContainer.gateway.start()
                withMain {
                    startForeground(
                        NOTIFICATION_ID,
                        buildNotification(
                            if (started.isSuccess) "网关服务运行中" else "启动失败，服务待命",
                            started.isSuccess
                        )
                    )
                }
            }
            return START_STICKY
        }

        startForeground(NOTIFICATION_ID, buildNotification("网关服务运行中", true))
        if (startedOnce) return START_STICKY
        startedOnce = true

        scope.launch {
            val install = AppContainer.core.ensure()
            val installed = install.getOrNull()?.contains("installed") == true
            install.onFailure { Log.w(TAG, "install failed: ${it.message}") }

            val desired = runCatching {
                AppContainer.settings.settings.first().desiredRunning
            }.getOrDefault(true)

            if (desired) {
                runCatching { AppContainer.profiles.pruneOrphanCaches() }
                    .onSuccess { if (it > 0) Log.i(TAG, "pruned $it orphan profile cache file(s)") }
                // 启动前重新编译策略，避免配置被外部回滚后策略静默失效
                runCatching { AppContainer.configCoordinator.apply("启动前策略") }
                    .onFailure { Log.w(TAG, "apply policies failed: ${it.message}") }
                val started = AppContainer.gateway.start()
                if (started.isFailure && installed) {
                    val previous = AppContainer.core.previousVersion()
                    if (previous.isNotBlank()) {
                        Log.w(TAG, "new core failed, rollback to $previous")
                        AppContainer.core.rollbackToPrevious().onSuccess {
                            AppContainer.gateway.start()
                        }.onFailure {
                            Log.w(TAG, "core rollback failed: ${it.message}")
                        }
                    }
                }
                started.onFailure { Log.w(TAG, "start failed: ${it.message}") }
                if (events == null) {
                    events = GatewayEvents(applicationContext).also { it.start() }
                }
            } else {
                AppContainer.gateway.refresh()
            }
            val current = AppContainer.gateway.state.value
            AppContainer.settings.update {
                it.copy(ipMode = current.mode, blockIpv6 = current.blockIpv6)
            }
            if (current.running) runCatching { updateHealthCheck() }
            startupCompleted = true
            withMain {
                startForeground(
                    NOTIFICATION_ID,
                    buildNotification(
                        if (current.running) "网关服务运行中" else "网关已停止，服务待命",
                        current.running
                    )
                )
            }
        }

        // 自动更新订阅：启动时检查一次，之后每 30 分钟检查；每个订阅按自己的间隔
        if (!auxiliaryLoopsStarted) {
            auxiliaryLoopsStarted = true
        // 热点/网络接口变化后 watchdog 会更新 .netsig，据此快速刷新健康状态，避免等待 10 分钟定时检查
        scope.launch {
            var lastSig: String? = null
            while (isActive) {
                val sig = runCatching {
                    AppContainer.shell.run("cat ${AppContainer.BASE}/.netsig 2>/dev/null", 5_000).stdout.trim()
                }.getOrDefault("")
                if (lastSig == null) {
                    lastSig = sig
                } else if (sig.isNotBlank() && sig != lastSig) {
                    lastSig = sig
                    if (startupCompleted) {
                        delay(500L)
                        runCatching { updateHealthCheck() }
                            .onFailure { Log.w(TAG, "interface health check: ${it.message}") }
                    }
                }
                delay(5_000L)
            }
        }
        scope.launch {
            while (isActive) {
                runCatching {
                    val updated = AppContainer.profiles.autoUpdateDue().getOrThrow()
                    if (updated > 0) Log.i(TAG, "auto updated $updated subscription(s)")
                    val providers = AppContainer.profiles.refreshDueProviders().getOrDefault(0)
                    if (providers > 0) {
                        Log.i(TAG, "auto refreshed providers for $providers subscription(s)")
                        runCatching { AppContainer.configCoordinator.apply("Provider 自动更新") }
                            .onFailure { Log.w(TAG, "provider auto apply: ${it.message}") }
                    }
                }.onFailure { Log.w(TAG, "auto update loop: ${it.message}") }
                delay(5 * 60_000L)
            }
        }

        // 设备策略：IP 跟随（DHCP 变化时重建规则），间隔可设置
        scope.launch {
            delay(30_000L)
            while (isActive) {
                if (AppContainer.gateway.state.value.running) {
                    val changed = runCatching { AppContainer.devicePolicies.ipSyncNeeded() }
                        .getOrNull()?.getOrDefault(false) ?: false
                    if (changed) {
                        runCatching { AppContainer.configCoordinator.apply("设备 IP 变化") }
                            .onFailure { Log.w(TAG, "device policy ip apply: ${it.message}") }
                    }
                }
                val seconds = runCatching {
                    AppContainer.settings.settings.first().ipFollowIntervalSec
                }.getOrDefault(60).coerceIn(30, 300)
                delay(seconds * 1000L)
            }
        }

        // 设备策略：延迟阈值调度。每 15 秒 tick 一次，按设备各自的间隔决定是否评估
        scope.launch {
            while (isActive) {
                runCatching { AppContainer.devicePolicies.evaluateRouting() }
                    .onFailure { Log.w(TAG, "device policy routing: ${it.message}") }
                runCatching { AppContainer.domainPolicies.evaluateRouting() }
                    .onFailure { Log.w(TAG, "domain policy routing: ${it.message}") }
                val refreshed = runCatching {
                    AppContainer.policyRefresh.evaluateAndRefresh().getOrDefault(0)
                }.getOrElse { error ->
                    Log.w(TAG, "policy refresh: ${error.message}")
                    0
                }
                if (refreshed > 0) Log.i(TAG, "policy refresh cycles: $refreshed")
                delay(15_000L)
            }
        }

        // 空闲连接自动清理：每 2 分钟检查一次，开关和阈值在「连接」页设置
        scope.launch {
            while (isActive) {
                delay(120_000L)
                runCatching { com.mihomo.gateway.core.ConnectionMaintenance.runAutoClean() }
                    .onFailure { Log.w(TAG, "auto clean idle: ${it.message}") }
            }
        }

        // Geo 数据：默认关闭，开启后按天检查；仅在到期时下载并重启内核
        scope.launch {
            delay(30_000L)
            while (isActive) {
                runCatching { maybeUpdateGeo() }
                    .onFailure { Log.w(TAG, "geo auto update: ${it.message}") }
                delay(6 * 60 * 60_000L)
            }
        }

        // 内核存活看护：期望运行时定期探测 API，异常退出后自动拉起并退避重试
        scope.launch {
            delay(10_000L)
            var failures = 0
            while (isActive) {
                if (!startupCompleted) {
                    delay(2_000L)
                    continue
                }
                val desired = runCatching {
                    AppContainer.settings.settings.first().desiredRunning
                }.getOrDefault(false)
                if (!desired) {
                    failures = 0
                    delay(15_000L)
                    continue
                }
                val alive = AppContainer.api.version().isSuccess
                if (alive) {
                    failures = 0
                    if (!AppContainer.gateway.state.value.running) {
                        runCatching { AppContainer.gateway.refresh() }
                    }
                } else {
                    Log.w(TAG, "core heartbeat failed, attempting restart")
                    val restarted = AppContainer.gateway.start()
                    if (restarted.isSuccess) {
                        failures = 0
                        runCatching { updateHealthCheck() }
                        withMain {
                            startForeground(
                                NOTIFICATION_ID,
                                buildNotification("网关服务运行中", true)
                            )
                        }
                    } else {
                        failures++
                        Log.w(TAG, "core restart failed: ${restarted.exceptionOrNull()?.message}")
                        withMain {
                            startForeground(
                                NOTIFICATION_ID,
                                buildNotification("内核未运行，正在自动重试…", false)
                            )
                        }
                    }
                }
                val waitMs = if (failures > 0) {
                    (15_000L * failures).coerceAtMost(120_000L)
                } else {
                    15_000L
                }
                delay(waitMs)
            }
        }

        // 自动健康检查：启动后已立即检查一次，之后每 10 分钟刷新首页状态
        scope.launch {
            while (isActive) {
                delay(10 * 60_000L)
                if (AppContainer.gateway.state.value.running) {
                    runCatching { updateHealthCheck() }
                        .onFailure { Log.w(TAG, "scheduled health check: ${it.message}") }
                }
            }
        }

        }
        return START_STICKY
    }

    private suspend fun updateHealthCheck() {
        val s = runCatching { AppContainer.settings.settings.first() }.getOrNull() ?: return
        val report = runCatching { AppContainer.health.check(s.ipv6Gateway, s.udpProxy) }.getOrNull() ?: return
        val now = System.currentTimeMillis()
        AppContainer.settings.update {
            it.copy(
                lastHealthAt = now,
                lastHealthOk = report.ok,
                lastHealthHasGateway = report.hasGateway,
                lastHealthDetail = report.detail.take(200)
            )
        }
        AppContainer.healthHistory.add(
            HealthHistoryRecord(
                time = now,
                ok = report.ok,
                hasGateway = report.hasGateway,
                detail = report.detail.take(200)
            )
        )
    }

    private suspend fun maybeUpdateGeo() {
        val s = AppContainer.settings.settings.first()
        if (!s.geoAutoUpdate) return
        val intervalDays = s.geoUpdateIntervalDays.coerceIn(1, 30)
        val now = System.currentTimeMillis()
        val due = s.lastGeoUpdateAt <= 0L ||
            now - s.lastGeoUpdateAt >= intervalDays * 24L * 60L * 60_000L
        if (!due) return

        val wasRunning = AppContainer.gateway.state.value.running
        val result = AppContainer.geoData.update(useProxy = wasRunning)
        // 失败时不要重启网关，避免自动更新失败反复中断所有客户端
        if (wasRunning && result.isSuccess && result.getOrNull()?.unchanged != true) {
            AppContainer.gateway.stop()
            AppContainer.gateway.start()
        }
        result.onSuccess { update ->
            AppContainer.settings.update {
                it.copy(
                    lastGeoUpdateAt = now,
                    geoLastCheckAt = now,
                    geoLastResult = "成功",
                    geoLastError = "",
                    geoLastVersion = update.version
                )
            }
            AppContainer.updateHistory.add(
                UpdateHistoryRecord(
                    time = now,
                    category = "Geo",
                    success = true,
                    title = "自动更新",
                    detail = "成功 ${update.version}"
                )
            )
            Log.i(TAG, "geo updated: ${update.version}")
        }.onFailure { e ->
            val error = e.message?.take(200).orEmpty()
            AppContainer.settings.update { settings ->
                settings.copy(
                    geoLastCheckAt = now,
                    geoLastResult = "失败",
                    geoLastError = error
                )
            }
            AppContainer.updateHistory.add(
                UpdateHistoryRecord(
                    time = now,
                    category = "Geo",
                    success = false,
                    title = "自动更新",
                    detail = error.ifBlank { "更新失败" }
                )
            )
            Log.w(TAG, "geo update failed: ${e.message}")
        }
    }

    private fun buildNotification(text: String, running: Boolean): Notification {
        val openIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this, 1,
            Intent(this, GatewayService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE
        )
        val builder = Notification.Builder(this, CHANNEL)
            .setContentTitle("NODUS")
            .setContentText(text)
            .setSmallIcon(com.mihomo.gateway.R.drawable.ic_notification)
            .setContentIntent(openIntent)
            .setOngoing(true)
        if (running) {
            builder.addAction(
                Notification.Action.Builder(null, "停止网关", stopIntent).build()
            )
        } else {
            val startIntent = PendingIntent.getService(
                this, 2,
                Intent(this, GatewayService::class.java).setAction(ACTION_START),
                PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(
                Notification.Action.Builder(null, "启动网关", startIntent).build()
            )
        }
        builder.addAction(
            Notification.Action.Builder(null, "打开", openIntent).build()
        )
        return builder.build()
    }

    private suspend fun withMain(block: () -> Unit) {
        kotlinx.coroutines.withContext(Dispatchers.Main) { block() }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        networkCallback?.let { callback ->
            runCatching {
                getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(callback)
            }
        }
        networkCallback = null
        events?.stop()
        events = null
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "mihomo_gateway"
        private const val NOTIFICATION_ID = 1
        private const val TAG = "GW-Service"
        const val ACTION_STOP = "com.mihomo.gateway.STOP"
        const val ACTION_START = "com.mihomo.gateway.START"
    }
}
