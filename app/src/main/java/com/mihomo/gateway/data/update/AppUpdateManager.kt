package com.mihomo.gateway.data.update

import com.mihomo.gateway.BuildConfig
import com.mihomo.gateway.data.store.SettingsStore
import com.mihomo.gateway.data.store.UpdateHistoryRecord
import com.mihomo.gateway.data.store.UpdateHistoryStore
import com.mihomo.gateway.model.AppUpdateInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

class AppUpdateManager(
    private val repository: AppUpdateRepository,
    private val settings: SettingsStore,
    private val history: UpdateHistoryStore
) {
    private val _available = MutableStateFlow<AppUpdateInfo?>(null)
    val available: StateFlow<AppUpdateInfo?> = _available.asStateFlow()

    private val _checking = MutableStateFlow(false)
    val checking: StateFlow<Boolean> = _checking.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val mutex = Mutex()

    suspend fun checkIfDue(force: Boolean = false): Result<AppUpdateInfo?> = mutex.withLock {
        val now = System.currentTimeMillis()
        if (!force) {
            val last = runCatching { settings.settings.first().appUpdateLastCheckAt }.getOrDefault(0L)
            if (now - last < CHECK_INTERVAL_MS) return Result.success(_available.value)
        }
        _checking.value = true
        _error.value = null
        val result = repository.latest(BuildConfig.VERSION_NAME)
        _checking.value = false
        if (result.isSuccess) {
            runCatching { settings.update { it.copy(appUpdateLastCheckAt = now) } }
            val info = result.getOrNull()
            _available.value = info
            history.add(
                UpdateHistoryRecord(
                    time = now,
                    category = "应用",
                    success = true,
                    title = "检查应用更新",
                    detail = if (info != null) "发现新版本 v${info.version}" else "当前已是最新版本"
                )
            )
        } else {
            // 失败后 1 小时再试，不把失败当成已完成的每日检查。
            runCatching {
                settings.update {
                    it.copy(appUpdateLastCheckAt = now - CHECK_INTERVAL_MS + RETRY_AFTER_FAILURE_MS)
                }
            }
            val message = result.exceptionOrNull()?.message ?: "检查更新失败"
            _error.value = message
            history.add(
                UpdateHistoryRecord(
                    time = now,
                    category = "应用",
                    success = false,
                    title = "检查应用更新",
                    detail = message.take(200)
                )
            )
        }
        result
    }

    suspend fun download(info: AppUpdateInfo, onProgress: (Int) -> Unit): Result<File> =
        repository.download(info, onProgress)

    companion object {
        private const val CHECK_INTERVAL_MS = 24 * 60 * 60 * 1000L
        private const val RETRY_AFTER_FAILURE_MS = 60 * 60 * 1000L
    }
}
