package com.mihomo.gateway.data.config

import android.content.Context
import com.mihomo.gateway.core.AppConfig
import com.mihomo.gateway.core.ShellExecutor
import com.mihomo.gateway.data.api.MihomoApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

sealed interface ConfigCommit {
    data object Unchanged : ConfigCommit
    data class Applied(val reloaded: Boolean) : ConfigCommit
}

data class ConfigMutation<T>(val commit: ConfigCommit, val value: T)

/**
 * config.yaml 的唯一写入口：
 * 读取 → 转换 → 校验 → 备份 → 原子替换 → reload（失败回滚）。
 *
 * 所有策略/规则/订阅相关的配置修改都必须经过这里，
 * 避免多个模块各自备份、各自 reload 造成的相互覆盖。
 */
class ConfigTransaction(
    private val context: Context,
    private val shell: ShellExecutor,
    private val api: MihomoApi,
    private val base: String = AppConfig.BASE_DIR
) {

    private val mutex = Mutex()

    suspend fun <T> mutate(
        reason: String,
        reload: Boolean,
        transform: (String) -> Pair<String, T>
    ): Result<ConfigMutation<T>> = withContext(Dispatchers.IO) {
        mutex.withLock {
            val original = shell.run("cat $base/config.yaml 2>/dev/null", 20_000).stdout
            if (original.isBlank()) {
                return@withLock Result.failure(IllegalStateException("读取配置失败"))
            }

            val (candidate, value) = try {
                transform(original)
            } catch (e: Exception) {
                return@withLock Result.failure(e)
            }

            if (candidate.trimEnd('\n') == original.trimEnd('\n')) {
                return@withLock Result.success(ConfigMutation(ConfigCommit.Unchanged, value))
            }

            val cache = File(context.cacheDir, "config.transaction.yaml")
            runCatching { cache.writeText(candidate) }
                .getOrElse { return@withLock Result.failure(it) }

            validate(cache)?.let {
                return@withLock Result.failure(IllegalStateException("$reason 配置校验失败: $it"))
            }

            val backup = "$base/config.yaml.bak.tx"
            val replace = shell.run(
                "cp -f $base/config.yaml $backup && cp -f ${cache.absolutePath} $base/config.yaml",
                20_000
            )
            if (replace.code != 0) {
                return@withLock Result.failure(IllegalStateException("$reason 写入配置失败"))
            }

            val running = coreRunning()
            if (reload && running) {
                val reloaded = api.reloadConfigs()
                if (reloaded.isFailure) {
                    val restore = shell.run("cp -f $backup $base/config.yaml", 20_000)
                    if (restore.code != 0) {
                        return@withLock Result.failure(
                            IllegalStateException(
                                "$reason 重载失败，回滚配置也失败: ${reloaded.exceptionOrNull()?.message}"
                            )
                        )
                    }
                    val rollbackReload = api.reloadConfigs()
                    if (rollbackReload.isFailure) {
                        return@withLock Result.failure(
                            IllegalStateException(
                                "$reason 重载失败，回滚重载也失败: ${rollbackReload.exceptionOrNull()?.message}"
                            )
                        )
                    }
                    return@withLock Result.failure(
                        IllegalStateException(
                            "$reason 重载失败，已回滚: ${reloaded.exceptionOrNull()?.message}"
                        )
                    )
                }
            }

            Result.success(ConfigMutation(ConfigCommit.Applied(reload && running), value))
        }
    }

    /** 校验候选配置；内核不存在时跳过校验，交给启动阶段。 */
    private suspend fun validate(cache: File): String? {
        val hasCore = shell.run("test -x $base/mihomo").code == 0
        if (!hasCore) return null
        val check = shell.run(
            "$base/mihomo -t -d $base -f ${cache.absolutePath}",
            30_000
        )
        return if (check.code == 0) null else check.stdout.take(500).ifBlank { "mihomo -t failed" }
    }

    private suspend fun coreRunning(): Boolean =
        shell.run("pidof mihomo").stdout.isNotBlank()
}
