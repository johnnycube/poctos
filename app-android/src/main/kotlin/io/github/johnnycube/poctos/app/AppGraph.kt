package io.github.johnnycube.poctos.app

import android.app.Application
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Binds
import dev.zacsweers.metro.DependencyGraph
import dev.zacsweers.metro.Provides
import dev.zacsweers.metro.SingleIn
import io.github.johnnycube.poctos.R
import io.github.johnnycube.poctos.app.clipboard.AndroidClipboardPort
import io.github.johnnycube.poctos.app.clipboard.SensitiveClipboard
import io.github.johnnycube.poctos.app.clusters.TalosconfigSources
import io.github.johnnycube.poctos.app.lock.AndroidScreenState
import io.github.johnnycube.poctos.app.lock.AppLock
import io.github.johnnycube.poctos.app.lock.screenOnAndDeviceUnlocked
import io.github.johnnycube.poctos.app.platform.AndroidLocalNetworkAccess
import io.github.johnnycube.poctos.app.platform.AndroidPock8sApp
import io.github.johnnycube.poctos.app.platform.AndroidWebBrowser
import io.github.johnnycube.poctos.app.platform.AssetLicenceTexts
import io.github.johnnycube.poctos.app.platform.ElapsedRealtimeTimeSource
import io.github.johnnycube.poctos.app.platform.FileAppSettingsStore
import io.github.johnnycube.poctos.app.platform.Storage
import io.github.johnnycube.poctos.data.db.OpenedClusterRepository
import io.github.johnnycube.poctos.data.db.PoctosDatabase
import io.github.johnnycube.poctos.data.db.SqlActionLog
import io.github.johnnycube.poctos.data.db.SqlClusterRepository
import io.github.johnnycube.poctos.data.db.SqlListSortStore
import io.github.johnnycube.poctos.data.db.SqlLocalDatabase
import io.github.johnnycube.poctos.data.demo.DemoActionLog
import io.github.johnnycube.poctos.data.demo.DemoClusterRow
import io.github.johnnycube.poctos.data.demo.DemoSessionFactory
import io.github.johnnycube.poctos.data.talos.TalosCertificateDates
import io.github.johnnycube.poctos.data.talos.TalosSessionFactory
import io.github.johnnycube.poctos.data.talos.TalosconfigImport
import io.github.johnnycube.poctos.data.talos.writes.TalosWriteChannels
import io.github.johnnycube.poctos.data.vault.AuthPrompt
import io.github.johnnycube.poctos.data.vault.BiometricPromptAuthenticator
import io.github.johnnycube.poctos.data.vault.ForegroundActivities
import io.github.johnnycube.poctos.data.vault.KeystoreCredentialVault
import io.github.johnnycube.poctos.data.vault.KeystoreReauthVerifier
import io.github.johnnycube.poctos.data.vault.KeystoreWrappingKey
import io.github.johnnycube.poctos.data.vault.SoftwareKeyPolicy
import io.github.johnnycube.poctos.data.vault.UserAuthenticator
import io.github.johnnycube.poctos.data.vault.WrappingKey
import io.github.johnnycube.poctos.domain.port.ActionLog
import io.github.johnnycube.poctos.domain.port.AppSettingsStore
import io.github.johnnycube.poctos.domain.port.CertificateDates
import io.github.johnnycube.poctos.domain.port.ClusterRepository
import io.github.johnnycube.poctos.domain.port.ClusterSessionFactory
import io.github.johnnycube.poctos.domain.port.ClusterSessions
import io.github.johnnycube.poctos.domain.port.CredentialVault
import io.github.johnnycube.poctos.domain.port.DemoCluster
import io.github.johnnycube.poctos.domain.port.IdGenerator
import io.github.johnnycube.poctos.domain.port.LicenceTexts
import io.github.johnnycube.poctos.domain.port.ListSortStore
import io.github.johnnycube.poctos.domain.port.LocalDatabase
import io.github.johnnycube.poctos.domain.port.LocalNetworkAccess
import io.github.johnnycube.poctos.domain.port.Pock8sApp
import io.github.johnnycube.poctos.domain.port.TalosconfigReader
import io.github.johnnycube.poctos.domain.port.WebBrowser
import io.github.johnnycube.poctos.domain.session.DefaultClusterSessions
import io.github.johnnycube.poctos.domain.usecase.about.OpenWebLink
import io.github.johnnycube.poctos.domain.usecase.bridge.CheckPock8s
import io.github.johnnycube.poctos.domain.usecase.bridge.OpenInPock8s
import io.github.johnnycube.poctos.domain.usecase.cluster.AcknowledgeClusterListLoss
import io.github.johnnycube.poctos.domain.usecase.cluster.AddDemoCluster
import io.github.johnnycube.poctos.domain.usecase.cluster.CheckCertificates
import io.github.johnnycube.poctos.domain.usecase.cluster.ClusterStore
import io.github.johnnycube.poctos.domain.usecase.cluster.ImportClusters
import io.github.johnnycube.poctos.domain.usecase.cluster.LoadCertificateNotices
import io.github.johnnycube.poctos.domain.usecase.cluster.LoadUnusableEntries
import io.github.johnnycube.poctos.domain.usecase.cluster.ObserveClusterListLoss
import io.github.johnnycube.poctos.domain.usecase.cluster.ObserveClusters
import io.github.johnnycube.poctos.domain.usecase.cluster.ObserveVaultState
import io.github.johnnycube.poctos.domain.usecase.cluster.PreviewTalosconfig
import io.github.johnnycube.poctos.domain.usecase.cluster.RemoveCluster
import io.github.johnnycube.poctos.domain.usecase.cluster.RequestLocalNetworkAccess
import io.github.johnnycube.poctos.domain.usecase.licence.ReadLicenceFile
import io.github.johnnycube.poctos.domain.usecase.list.LoadListSort
import io.github.johnnycube.poctos.domain.usecase.list.SaveListSort
import io.github.johnnycube.poctos.domain.usecase.lock.LockApp
import io.github.johnnycube.poctos.domain.usecase.lock.MayStartOver
import io.github.johnnycube.poctos.domain.usecase.lock.ResetApp
import io.github.johnnycube.poctos.domain.usecase.lock.UnlockApp
import io.github.johnnycube.poctos.domain.usecase.lock.WhileUnlocked
import io.github.johnnycube.poctos.domain.usecase.logs.FollowLog
import io.github.johnnycube.poctos.domain.usecase.machine.FindKubernetesApi
import io.github.johnnycube.poctos.domain.usecase.machine.LoadDisks
import io.github.johnnycube.poctos.domain.usecase.machine.LoadEtcdMembers
import io.github.johnnycube.poctos.domain.usecase.machine.LoadEtcdStatus
import io.github.johnnycube.poctos.domain.usecase.machine.LoadMachine
import io.github.johnnycube.poctos.domain.usecase.machine.LoadMachineStatus
import io.github.johnnycube.poctos.domain.usecase.machine.LoadMembers
import io.github.johnnycube.poctos.domain.usecase.machine.LoadMounts
import io.github.johnnycube.poctos.domain.usecase.machine.LoadNetwork
import io.github.johnnycube.poctos.domain.usecase.machine.ObserveReloads
import io.github.johnnycube.poctos.domain.usecase.settings.ChangeRowSize
import io.github.johnnycube.poctos.domain.usecase.settings.ObserveAppSettings
import io.github.johnnycube.poctos.domain.usecase.write.CloseWriteWindow
import io.github.johnnycube.poctos.domain.usecase.write.FollowMachineWrite
import io.github.johnnycube.poctos.domain.usecase.write.ObserveLastWrite
import io.github.johnnycube.poctos.domain.usecase.write.ObserveWriteAccess
import io.github.johnnycube.poctos.domain.usecase.write.ObserveWriteHold
import io.github.johnnycube.poctos.domain.usecase.write.ObserveWriteWindows
import io.github.johnnycube.poctos.domain.usecase.write.PlanMachineWrite
import io.github.johnnycube.poctos.domain.usecase.write.RequestWriteWindow
import io.github.johnnycube.poctos.domain.usecase.write.SendMachineWrite
import io.github.johnnycube.poctos.domain.write.MachineHolds
import io.github.johnnycube.poctos.domain.write.ReauthPrompt
import io.github.johnnycube.poctos.domain.write.ReauthProofVerifier
import io.github.johnnycube.poctos.domain.write.ReauthPurpose
import io.github.johnnycube.poctos.domain.write.SeenLeaving
import io.github.johnnycube.poctos.domain.write.WriteWindow
import io.github.johnnycube.poctos.feature.logs.LogsUseCases
import io.github.johnnycube.poctos.feature.machines.MachineUseCases
import io.github.johnnycube.poctos.feature.machines.MachineWritesUseCases
import io.github.johnnycube.poctos.feature.shell.ShellUseCases
import io.github.johnnycube.poctos.feature.shell.about.AboutUseCases
import io.github.johnnycube.poctos.feature.shell.licences.LicencesUseCases
import io.github.johnnycube.poctos.feature.shell.settings.SettingsUseCases
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.util.UUID
import kotlin.time.Clock
import kotlin.time.TimeSource

/**
 * Singletons of the app: clocks, the persistence, vault and gateway adapters behind the domain's ports, the app lock,
 * and the use cases of the shell, the import, the machine screens and the log viewer. The demo cluster (data-demo) stands before
 * the gateway and before the action log, in every build, and takes what is its own by the cluster's id.
 */
@DependencyGraph(AppScope::class)
interface AppGraph {
    val appLock: AppLock
    val credentialVault: KeystoreCredentialVault
    val foregroundActivities: ForegroundActivities
    val shellUseCases: ShellUseCases
    val machineUseCases: MachineUseCases
    val machineWritesUseCases: MachineWritesUseCases
    val logsUseCases: LogsUseCases
    val sensitiveClipboard: SensitiveClipboard
    val previewTalosconfig: PreviewTalosconfig
    val importClusters: ImportClusters
    val clusterStore: ClusterStore
    val observeVaultState: ObserveVaultState
    val whileUnlocked: WhileUnlocked
    val talosconfigSources: TalosconfigSources
    val localNetworkAccess: AndroidLocalNetworkAccess
    val clusterRepository: ClusterRepository
    val localDatabase: LocalDatabase
    val writeWindow: WriteWindow
    val talosSessionFactory: TalosSessionFactory
    val demoSessionFactory: DemoSessionFactory
    val clusterSessionFactory: ClusterSessionFactory
    val actionLog: ActionLog
    val talosWriteChannels: TalosWriteChannels
    val sendMachineWrite: SendMachineWrite
    val machineHolds: MachineHolds
    val licencesUseCases: LicencesUseCases
    val aboutUseCases: AboutUseCases
    val settingsUseCases: SettingsUseCases
    val observeAppSettings: ObserveAppSettings

    @DependencyGraph.Factory
    fun interface Factory {
        fun create(@Provides application: Application): AppGraph
    }

    @Provides
    fun provideShellUseCases(
        observeClusters: ObserveClusters,
        removeCluster: RemoveCluster,
        checkCertificates: CheckCertificates,
        observeWriteWindows: ObserveWriteWindows,
        observeClusterListLoss: ObserveClusterListLoss,
        acknowledgeClusterListLoss: AcknowledgeClusterListLoss,
        addDemoCluster: AddDemoCluster,
    ): ShellUseCases = ShellUseCases(
        observeClusters,
        removeCluster,
        checkCertificates,
        observeWriteWindows,
        observeClusterListLoss,
        acknowledgeClusterListLoss,
        addDemoCluster,
    )

    @Provides
    fun provideMachineUseCases(
        loadMembers: LoadMembers,
        loadMachineStatus: LoadMachineStatus,
        loadMachine: LoadMachine,
        observeReloads: ObserveReloads,
        requestLocalNetworkAccess: RequestLocalNetworkAccess,
        whileUnlocked: WhileUnlocked,
        loadEtcdStatus: LoadEtcdStatus,
        loadEtcdMembers: LoadEtcdMembers,
        loadCertificateNotices: LoadCertificateNotices,
        loadUnusableEntries: LoadUnusableEntries,
        loadDisks: LoadDisks,
        loadNetwork: LoadNetwork,
        loadMounts: LoadMounts,
        loadListSort: LoadListSort,
        saveListSort: SaveListSort,
        findKubernetesApi: FindKubernetesApi,
        checkPock8s: CheckPock8s,
        openInPock8s: OpenInPock8s,
    ): MachineUseCases = MachineUseCases(
        loadMembers,
        loadMachineStatus,
        loadMachine,
        observeReloads,
        requestLocalNetworkAccess,
        whileUnlocked,
        loadEtcdStatus,
        loadEtcdMembers,
        loadCertificateNotices,
        loadUnusableEntries,
        loadDisks,
        loadNetwork,
        loadMounts,
        loadListSort,
        saveListSort,
        findKubernetesApi,
        checkPock8s,
        openInPock8s,
    )

    @Provides
    fun provideMachineWritesUseCases(
        observeWriteAccess: ObserveWriteAccess,
        requestWriteWindow: RequestWriteWindow,
        closeWriteWindow: CloseWriteWindow,
        observeLastWrite: ObserveLastWrite,
        observeWriteHold: ObserveWriteHold,
        planMachineWrite: PlanMachineWrite,
        sendMachineWrite: SendMachineWrite,
        followMachineWrite: FollowMachineWrite,
        observeReloads: ObserveReloads,
        whileUnlocked: WhileUnlocked,
    ): MachineWritesUseCases = MachineWritesUseCases(
        observeWriteAccess,
        requestWriteWindow,
        closeWriteWindow,
        observeLastWrite,
        observeWriteHold,
        planMachineWrite,
        sendMachineWrite,
        followMachineWrite,
        observeReloads,
        whileUnlocked,
    )

    @Provides
    fun provideLogsUseCases(
        followLog: FollowLog,
        observeReloads: ObserveReloads,
        requestLocalNetworkAccess: RequestLocalNetworkAccess,
        whileUnlocked: WhileUnlocked,
    ): LogsUseCases = LogsUseCases(followLog, observeReloads, requestLocalNetworkAccess, whileUnlocked)

    /** Android 17's local network permission; app-scoped so an answer that arrives after a rotation finds its waiter. */
    @Provides
    @SingleIn(AppScope::class)
    fun provideLocalNetworkAccess(application: Application): AndroidLocalNetworkAccess = AndroidLocalNetworkAccess(application)

    @Binds
    val AndroidLocalNetworkAccess.bindLocalNetworkAccess: LocalNetworkAccess

    /** pock8s on this device, for "Open in pock8s". */
    @Provides
    @SingleIn(AppScope::class)
    fun providePock8sApp(application: Application): Pock8sApp = AndroidPock8sApp(application, Dispatchers.IO)

    /** The document picker and the clipboard of the import; app-scoped so a picked file survives a rotation. */
    @Provides
    @SingleIn(AppScope::class)
    fun provideTalosconfigSources(application: Application, appLock: AppLock): TalosconfigSources =
        TalosconfigSources(application, appLock.state)

    /** The licence texts of the licence screen: the APK's own assets, no network. */
    @Provides
    @SingleIn(AppScope::class)
    fun provideLicenceTexts(application: Application): LicenceTexts = AssetLicenceTexts(application.assets, Dispatchers.IO)

    @Provides
    @SingleIn(AppScope::class)
    fun provideLicencesUseCases(readLicenceFile: ReadLicenceFile): LicencesUseCases = LicencesUseCases(readLicenceFile)

    /** The app's own settings; read here once, when the first screen asks for them. */
    @Provides
    @SingleIn(AppScope::class)
    fun provideAppSettingsStore(application: Application): AppSettingsStore =
        FileAppSettingsStore(Storage.appSettingsFile(application), Dispatchers.IO)

    @Provides
    fun provideSettingsUseCases(observeAppSettings: ObserveAppSettings, changeRowSize: ChangeRowSize): SettingsUseCases =
        SettingsUseCases(observeAppSettings, changeRowSize)

    /** The browser, for the fixed addresses of the About screen. */
    @Provides
    @SingleIn(AppScope::class)
    fun provideWebBrowser(application: Application): WebBrowser = AndroidWebBrowser(application)

    /** The version is the installed package's, so the screen shows what Android shows. */
    @Provides
    @SingleIn(AppScope::class)
    fun provideAboutUseCases(
        application: Application,
        openWebLink: OpenWebLink,
        timeSource: TimeSource.WithComparableMarks,
    ): AboutUseCases = AboutUseCases(
        version = application.packageManager.getPackageInfo(application.packageName, 0).versionName.orEmpty(),
        openWebLink = openWebLink,
        timeSource = timeSource,
    )

    @Provides
    @SingleIn(AppScope::class)
    fun provideClock(): Clock = Clock.System

    /** Monotonic time for the background timeout that keeps counting in deep sleep and ignores the user's clock. */
    @Provides
    @SingleIn(AppScope::class)
    fun provideTimeSource(): TimeSource.WithComparableMarks = ElapsedRealtimeTimeSource

    /** Main-thread scope for the app lock, whose state must change before the next frame. */
    @Provides
    @SingleIn(AppScope::class)
    fun provideAppScope(): CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    @Provides
    fun provideIdGenerator(): IdGenerator = IdGenerator { UUID.randomUUID().toString() }

    // Persistence (data-db). Statements run on the IO dispatcher. The database opens as a step after the unlock
    // (`DatabaseGate`), and the screens behind it read from it only then.

    @Provides
    @SingleIn(AppScope::class)
    fun provideSqlLocalDatabase(application: Application): SqlLocalDatabase = Storage.database(application)

    @Binds
    val SqlLocalDatabase.bindLocalDatabase: LocalDatabase

    @Provides
    fun provideDatabase(local: SqlLocalDatabase): PoctosDatabase = local.database

    @Provides
    @SingleIn(AppScope::class)
    fun provideClusterRepository(database: PoctosDatabase, local: LocalDatabase): ClusterRepository =
        OpenedClusterRepository(SqlClusterRepository(database, Dispatchers.IO), local)

    /** The demo's rows stay in memory; those of every other cluster go to the database (spec, "The demo cluster"). */
    @Provides
    @SingleIn(AppScope::class)
    fun provideActionLog(database: PoctosDatabase): ActionLog = DemoActionLog(SqlActionLog(database, Dispatchers.IO))

    @Provides
    @SingleIn(AppScope::class)
    fun provideListSortStore(database: PoctosDatabase): ListSortStore = SqlListSortStore(database, Dispatchers.IO)

    // Writes (spec, "Writes"). The write authority (WriteWindow, OpenWriteWindow, SendMachineWrite) comes from the
    // domain's `@Inject` constructors, which are private: one window for the process, on the time source above, which
    // counts deep sleep, with the re-authentication verifier bound below, fixed for its life, and the cluster repository.

    // So does `MachineHolds`, one for the process: what a write holds, whichever screen or registration sent it.

    /** What the polls saw of machines leaving, for the etcd judgement of the next write: one for the process. */
    @Provides
    @SingleIn(AppScope::class)
    fun provideSeenLeaving(): SeenLeaving = SeenLeaving()

    /** The only issuer of re-authentication proofs: the vault key's cipher through the system prompt, once per window. */
    @Provides
    @SingleIn(AppScope::class)
    fun provideReauthVerifier(
        application: Application,
        vaultKey: WrappingKey,
        authenticator: UserAuthenticator,
        timeSource: TimeSource.WithComparableMarks,
    ): KeystoreReauthVerifier = KeystoreReauthVerifier(vaultKey, authenticator, timeSource, Dispatchers.IO, promptFor = { purpose ->
        when (purpose) {
            is ReauthPurpose.OpenWriteWindow -> AuthPrompt(
                title = application.getString(R.string.prompt_write_window_title),
                subtitle = application.getString(R.string.prompt_write_window_subtitle),
            )
        }
    })

    @Binds
    val KeystoreReauthVerifier.bindReauthPrompt: ReauthPrompt

    @Binds
    val KeystoreReauthVerifier.bindReauthProofVerifier: ReauthProofVerifier

    // Vault (data-vault).

    @Provides
    @SingleIn(AppScope::class)
    fun provideForegroundActivities(): ForegroundActivities = ForegroundActivities()

    @Provides
    @SingleIn(AppScope::class)
    fun provideUserAuthenticator(activities: ForegroundActivities): UserAuthenticator = BiometricPromptAuthenticator(activities)

    /**
     * Software keys only in a debuggable build, which the policy checks itself: the emulator's KeyMint is software, and
     * the lock screen says so whenever it is in use. A release build refuses them.
     */
    @Provides
    fun provideSoftwareKeyPolicy(application: Application): SoftwareKeyPolicy = SoftwareKeyPolicy.allowWhenDebuggable(application)

    @Provides
    @SingleIn(AppScope::class)
    fun provideVaultKey(application: Application, softwareKeys: SoftwareKeyPolicy): WrappingKey =
        KeystoreWrappingKey(application, KeystoreWrappingKey.VAULT_ALIAS, userAuthentication = true, softwareKeys = softwareKeys)

    @Provides
    @SingleIn(AppScope::class)
    fun provideCredentialVault(application: Application, vaultKey: WrappingKey, authenticator: UserAuthenticator): KeystoreCredentialVault =
        KeystoreCredentialVault(
            file = Storage.vaultFile(application),
            vaultKey = vaultKey,
            authenticator = authenticator,
            unlockPrompt = AuthPrompt(
                title = application.getString(R.string.prompt_unlock_title),
                subtitle = application.getString(R.string.prompt_unlock_subtitle),
            ),
            ioContext = Dispatchers.IO,
        )

    @Binds
    val KeystoreCredentialVault.bindCredentialVault: CredentialVault

    // Sessions and the gateway (data-talos).

    @Binds
    val DefaultClusterSessions.bindClusterSessions: ClusterSessions

    /**
     * The gateway, with the graph's one write channel: every session's writes come from it. The client key leaves the
     * vault only when a session opens, and lives as long as that session.
     */
    @Provides
    @SingleIn(AppScope::class)
    fun provideTalosSessionFactory(channels: TalosWriteChannels): TalosSessionFactory = TalosSessionFactory(Dispatchers.IO, channels)

    /**
     * The demo cluster in front of the gateway, which every other cluster goes to. One for the process, as its machines are: a
     * reboot goes on while the app is locked. It takes the tickets of the graph's one window, as the write channel does.
     */
    @Provides
    @SingleIn(AppScope::class)
    fun provideDemoSessionFactory(
        gateway: TalosSessionFactory,
        window: WriteWindow,
        clock: Clock,
        timeSource: TimeSource.WithComparableMarks,
    ): DemoSessionFactory = DemoSessionFactory(gateway, window, clock, timeSource)

    @Binds
    val DemoSessionFactory.bindClusterSessionFactory: ClusterSessionFactory

    @Provides
    fun provideDemoCluster(): DemoCluster = DemoClusterRow()

    /**
     * The CA's end date for the certificate warnings, read with Bouncy Castle as at the import. One for the app, so
     * Home and the member list share the dates it keeps.
     */
    @Provides
    @SingleIn(AppScope::class)
    fun provideCertificateDates(): CertificateDates = TalosCertificateDates(Dispatchers.Default)

    @Provides
    fun provideTalosconfigReader(clock: Clock): TalosconfigReader = TalosconfigImport(clock, Dispatchers.Default)

    @Provides
    @SingleIn(AppScope::class)
    fun provideSensitiveClipboard(
        application: Application,
        scope: CoroutineScope,
        timeSource: TimeSource.WithComparableMarks,
    ): SensitiveClipboard = SensitiveClipboard(
        AndroidClipboardPort(application),
        scope,
        timeSource,
        interactive = AndroidScreenState(application)::isInteractive,
    )

    @Provides
    @SingleIn(AppScope::class)
    fun provideAppLock(
        unlockApp: UnlockApp,
        lockApp: LockApp,
        vault: KeystoreCredentialVault,
        timeSource: TimeSource.WithComparableMarks,
        scope: CoroutineScope,
        clipboard: SensitiveClipboard,
        writeWindow: WriteWindow,
        reauth: KeystoreReauthVerifier,
        application: Application,
        clusterStore: ClusterStore,
        resetApp: ResetApp,
        mayStartOver: MayStartOver,
    ): AppLock = AppLock(
        unlockApp,
        lockApp,
        vault.state,
        timeSource,
        scope,
        writeWindow,
        onLock = {
            clipboard.onLock()
            reauth.revokeAll()
        },
        onPromptClosed = clipboard::retryDueClear,
        canPrompt = { screenOnAndDeviceUnlocked(application) },
        onUnlocked = clusterStore::removeLeftBehind,
        resetApp = resetApp::invoke,
        mayStartOver = mayStartOver::invoke,
    )
}
