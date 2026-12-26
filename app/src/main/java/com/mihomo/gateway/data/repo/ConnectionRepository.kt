package com.mihomo.gateway.data.repo

import com.mihomo.gateway.core.ConnectionActivityTracker
import com.mihomo.gateway.data.api.MihomoApi
import com.mihomo.gateway.model.ConnectionInfo

/**
 * 连接列表/关闭的统一入口：集中处理内核 /connections 请求与活跃度标注，
 * 避免 Overview、Connections、后台维护各自调用 API 并重复标注。
 */
interface ConnectionRepository {
    suspend fun current(): Result<List<ConnectionInfo>>
    suspend fun close(id: String): Result<Unit>
    suspend fun closeAll(): Result<Unit>
    fun cleanCandidates(connections: List<ConnectionInfo>): List<ConnectionInfo>
    fun autoCleanCandidates(connections: List<ConnectionInfo>): List<ConnectionInfo>
}

class ConnectionRepositoryImpl(
    private val api: MihomoApi,
    private val activity: ConnectionActivityTracker
) : ConnectionRepository {

    override suspend fun current(): Result<List<ConnectionInfo>> =
        api.connections().map { activity.annotate(it) }

    override suspend fun close(id: String): Result<Unit> = api.closeConnection(id)

    override suspend fun closeAll(): Result<Unit> = api.closeAllConnections()

    override fun cleanCandidates(connections: List<ConnectionInfo>): List<ConnectionInfo> =
        activity.cleanCandidates(connections)

    override fun autoCleanCandidates(connections: List<ConnectionInfo>): List<ConnectionInfo> =
        activity.autoCleanCandidates(connections)
}
