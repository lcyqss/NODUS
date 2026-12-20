package com.mihomo.gateway.ui.logs

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mihomo.gateway.data.api.MihomoApi
import com.mihomo.gateway.data.store.LogStore
import com.mihomo.gateway.di.AppContainer
import com.mihomo.gateway.model.LogEntry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class LogsViewModel(
    private val api: MihomoApi = AppContainer.api,
    private val logStore: LogStore = AppContainer.logStore
) : ViewModel() {

    private val _logs = MutableStateFlow<List<LogEntry>>(emptyList())
    val logs: StateFlow<List<LogEntry>> = _logs.asStateFlow()

    private val _level = MutableStateFlow("info")
    val level: StateFlow<String> = _level.asStateFlow()

    private val _paused = MutableStateFlow(false)
    val paused: StateFlow<Boolean> = _paused.asStateFlow()

    private var job: Job? = null

    init {
        viewModelScope.launch {
            val saved = withContext(Dispatchers.IO) {
                runCatching { logStore.readTail(MAX_LINES) }.getOrDefault(emptyList())
            }
            if (saved.isNotEmpty()) {
                _logs.update { current ->
                    (saved + current)
                        .distinctBy { Triple(it.time, it.level, it.payload) }
                        .takeLast(MAX_LINES)
                }
            }
        }
    }

    fun setLevel(level: String) {
        _level.value = level
    }

    fun start(level: String = _level.value, clear: Boolean = true) {
        job?.cancel()
        _level.value = level
        if (clear) _logs.value = emptyList()
        _paused.value = false
        job = viewModelScope.launch {
            var backoff = 1_000L
            while (isActive) {
                try {
                    api.logFlow(level).collect { entry ->
                        backoff = 1_000L
                        _logs.update { current -> (current + entry).takeLast(MAX_LINES) }
                        withContext(Dispatchers.IO) {
                            runCatching { logStore.append(entry) }
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // 内核停止/WS 断开：退避后自动重连，避免未捕获异常导致崩溃
                }
                if (!isActive) break
                delay(backoff)
                backoff = (backoff * 2).coerceAtMost(10_000L)
            }
        }
    }

    fun pause() {
        job?.cancel()
        job = null
        _paused.value = true
    }

    fun resume() {
        start(_level.value, clear = false)
    }

    fun clear() {
        _logs.value = emptyList()
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { logStore.clear() }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
    }

    companion object {
        private const val MAX_LINES = 500
    }
}
