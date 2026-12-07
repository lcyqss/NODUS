package com.mihomo.gateway.data.config

import kotlinx.coroutines.sync.Mutex

/**
 * 串行化所有对 config.yaml 的读-改-写。
 * 设备策略、域名策略和订阅安装都可能重建配置，若并发执行会互相覆盖。
 */
object ConfigWriteLock {
    val mutex = Mutex()
}
