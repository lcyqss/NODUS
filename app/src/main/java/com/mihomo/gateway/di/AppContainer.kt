package com.mihomo.gateway.di

import com.mihomo.gateway.core.AppConfig
import android.content.Context
import com.mihomo.gateway.core.AssetInstaller
import com.mihomo.gateway.core.ConnectionActivityTracker
import com.mihomo.gateway.core.CoreInstaller
import com.mihomo.gateway.core.GatewayHealthChecker
import com.mihomo.gateway.core.NeighborResolver
import com.mihomo.gateway.core.ShellExecutor
import com.mihomo.gateway.core.ShellExecutorImpl
import com.mihomo.gateway.data.api.MihomoApi
import com.mihomo.gateway.data.api.MihomoApiImpl
import com.mihomo.gateway.data.catalog.NodeCatalogRepository
import com.mihomo.gateway.data.catalog.NodeCatalogRepositoryImpl
import com.mihomo.gateway.data.config.ConfigCoordinator
import com.mihomo.gateway.data.config.ConfigTransaction
import com.mihomo.gateway.data.policy.DevicePolicyRepository
import com.mihomo.gateway.data.policy.DevicePolicyRepositoryImpl
import com.mihomo.gateway.data.policy.PolicyRefreshCoordinator
import com.mihomo.gateway.data.policy.SelectorEvaluator
import com.mihomo.gateway.data.policy.PolicyBackupService
import com.mihomo.gateway.data.tags.NodeTagRepository
import com.mihomo.gateway.data.tags.ConditionTemplateRepository
import com.mihomo.gateway.data.tags.ConditionTemplateRepositoryImpl
import com.mihomo.gateway.data.tags.NodeTagRepositoryImpl
import com.mihomo.gateway.data.repo.ConnectionRepository
import com.mihomo.gateway.data.repo.ConnectionRepositoryImpl
import com.mihomo.gateway.data.repo.ProxyRepository
import com.mihomo.gateway.data.repo.ProxyRepositoryImpl
import com.mihomo.gateway.data.repo.CoreUpdateRepository
import com.mihomo.gateway.data.repo.CoreUpdateRepositoryImpl
import com.mihomo.gateway.data.repo.GeoDataRepository
import com.mihomo.gateway.data.repo.GeoDataRepositoryImpl
import com.mihomo.gateway.data.repo.GatewayController
import com.mihomo.gateway.data.repo.GatewayControllerImpl
import com.mihomo.gateway.data.repo.ProfileRepository
import com.mihomo.gateway.data.repo.ProfileRepositoryImpl
import com.mihomo.gateway.data.repo.RuleRepository
import com.mihomo.gateway.data.repo.RuleRepositoryImpl
import com.mihomo.gateway.data.store.DeviceHistoryStore
import com.mihomo.gateway.data.store.BranchSnapshotStore
import com.mihomo.gateway.data.store.HealthHistoryStore
import com.mihomo.gateway.data.store.LogStore
import com.mihomo.gateway.data.store.RuleSnapshotStore
import com.mihomo.gateway.data.store.RuleStore
import com.mihomo.gateway.data.store.SettingsStore
import com.mihomo.gateway.data.store.SettingsStoreImpl
import com.mihomo.gateway.data.store.UpdateHistoryStore
import com.mihomo.gateway.data.update.AppUpdateManager
import com.mihomo.gateway.data.update.AppUpdateRepositoryImpl

/**
 * 组合根：唯一允许知道所有实现的地方。
 */
object AppContainer {

    const val SECRET = AppConfig.SECRET
    const val BASE = AppConfig.BASE_DIR

    /** 连接活跃度跟踪：首页和连接页共用，保证「活跃 / 空闲」口径一致。 */
    private val connectionActivity = ConnectionActivityTracker()

    lateinit var shell: ShellExecutor
        private set
    lateinit var navigator: AppNavigator
        private set
    lateinit var api: MihomoApi
        private set
    lateinit var connections: ConnectionRepository
        private set
    lateinit var proxies: ProxyRepository
        private set
    lateinit var configTransaction: ConfigTransaction
        private set
    lateinit var configCoordinator: ConfigCoordinator
        private set
    lateinit var ruleSnapshot: RuleSnapshotStore
        private set
    lateinit var domainSnapshot: RuleSnapshotStore
        private set
    lateinit var selectorEvaluator: SelectorEvaluator
        private set
    lateinit var gateway: GatewayController
        private set
    lateinit var geoData: GeoDataRepository
    lateinit var coreUpdates: CoreUpdateRepository
        private set
    lateinit var profiles: ProfileRepository
        private set
    lateinit var policyRefresh: PolicyRefreshCoordinator
        private set
    lateinit var settings: SettingsStore
        private set
    lateinit var deviceHistory: DeviceHistoryStore
        private set
    lateinit var logStore: LogStore
        private set
    lateinit var updateHistory: UpdateHistoryStore
        private set
    lateinit var healthHistory: HealthHistoryStore
        private set
    lateinit var branchSnapshots: BranchSnapshotStore
        private set
    lateinit var core: CoreInstaller
        private set
    lateinit var health: GatewayHealthChecker
        private set
    lateinit var neighbors: NeighborResolver
        private set
    lateinit var rules: RuleRepository
        private set
    lateinit var devicePolicies: DevicePolicyRepository
        private set
    lateinit var domainPolicies: com.mihomo.gateway.data.policy.DomainPolicyRepository
        private set
    lateinit var nodeTags: NodeTagRepository
        private set
    lateinit var nodeCatalog: NodeCatalogRepository
        private set
    lateinit var conditionTemplates: ConditionTemplateRepository
        private set
    lateinit var policyBackup: PolicyBackupService
        private set
    lateinit var appUpdates: AppUpdateManager
        private set

    private var initialized = false

    lateinit var appContext: Context
        private set

    fun init(context: Context) {
        if (initialized) return
        initialized = true

        val app = context.applicationContext
        appContext = app
        navigator = AppNavigator()
        shell = ShellExecutorImpl()
        api = MihomoApiImpl(secret = SECRET)
        connections = ConnectionRepositoryImpl(api, connectionActivity)
        configTransaction = ConfigTransaction(app, shell, api, BASE)
        ruleSnapshot = RuleSnapshotStore(app)
        domainSnapshot = RuleSnapshotStore(app, "applied_domain_rules.txt")
        gateway = GatewayControllerImpl(shell, api, configTransaction, base = BASE)
        settings = SettingsStoreImpl(app)
        deviceHistory = DeviceHistoryStore(app)
        logStore = LogStore(app)
        updateHistory = UpdateHistoryStore(app)
        healthHistory = HealthHistoryStore(app)
        branchSnapshots = BranchSnapshotStore(app)
        core = AssetInstaller(app, shell, base = BASE)
        health = GatewayHealthChecker(shell, api)
        neighbors = NeighborResolver(shell)
        rules = RuleRepositoryImpl(
            api = api,
            store = RuleStore(app),
            snapshot = ruleSnapshot
        )
        nodeCatalog = NodeCatalogRepositoryImpl(app, settings, api)
        proxies = ProxyRepositoryImpl(api, nodeCatalog)
        selectorEvaluator = SelectorEvaluator(proxies)
        nodeTags = NodeTagRepositoryImpl(settings)
        conditionTemplates = ConditionTemplateRepositoryImpl(settings)
        policyBackup = PolicyBackupService(settings)
        appUpdates = AppUpdateManager(AppUpdateRepositoryImpl(app), settings, updateHistory)
        devicePolicies = DevicePolicyRepositoryImpl(
            context = app,
            settings = settings,
            catalog = nodeCatalog,
            tagRepository = nodeTags,
            neighbors = neighbors,
            shell = shell,
            api = api,
            selectorEvaluator = selectorEvaluator,
            branchStore = branchSnapshots,
            base = BASE
        )
        domainPolicies = com.mihomo.gateway.data.policy.DomainPolicyRepository(
            settings = settings,
            catalog = nodeCatalog,
            tagRepository = nodeTags,
            proxies = proxies,
            selectorEvaluator = selectorEvaluator,
            branchStore = branchSnapshots
        )
        configCoordinator = ConfigCoordinator(
            shell = shell,
            rules = rules,
            devicePolicies = devicePolicies,
            domainPolicies = domainPolicies,
            transaction = configTransaction,
            snapshot = ruleSnapshot,
            domainSnapshot = domainSnapshot,
            nodeCatalog = nodeCatalog,
            branchSnapshots = branchSnapshots,
            base = BASE
        )
        geoData = GeoDataRepositoryImpl(app, shell, base = BASE)
        coreUpdates = CoreUpdateRepositoryImpl(app)
        profiles = ProfileRepositoryImpl(
            context = app,
            shell = shell,
            api = api,
            settings = settings,
            coreInstaller = core,
            rules = rules,
            devicePolicies = devicePolicies,
            domainPolicies = domainPolicies,
            configTransaction = configTransaction,
            snapshot = ruleSnapshot,
            domainSnapshot = domainSnapshot,
            nodeCatalog = nodeCatalog,
            branchSnapshots = branchSnapshots,
            base = BASE
        )
        policyRefresh = PolicyRefreshCoordinator(
            settings = settings,
            branchStore = branchSnapshots,
            devicePolicies = devicePolicies,
            domainPolicies = domainPolicies,
            configCoordinator = configCoordinator,
            profiles = profiles,
            api = api
        )
    }
}
