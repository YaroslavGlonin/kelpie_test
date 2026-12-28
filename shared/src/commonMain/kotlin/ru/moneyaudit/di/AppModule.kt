package ru.moneyaudit.di

import ru.moneyaudit.AppInfo
import ru.moneyaudit.ab.ExperimentService
import ru.moneyaudit.ab.KillSwitch
import ru.moneyaudit.ab.DefaultKillSwitch
import ru.moneyaudit.analytics.BufferedEventTracker
import ru.moneyaudit.analytics.CommonAttributes
import ru.moneyaudit.analytics.EventSink
import ru.moneyaudit.analytics.EventTracker
import ru.moneyaudit.analytics.InMemoryEventSink
import ru.moneyaudit.audit.AuditAction
import ru.moneyaudit.audit.AuditCoordinator
import ru.moneyaudit.audit.AuditEffect
import ru.moneyaudit.audit.AuditReducer
import ru.moneyaudit.audit.AuditState
import ru.moneyaudit.core.AppClock
import ru.moneyaudit.core.DefaultStore
import ru.moneyaudit.core.HashingIdGenerator
import ru.moneyaudit.core.IdGenerator
import ru.moneyaudit.core.Store
import ru.moneyaudit.core.SystemClock
import ru.moneyaudit.data.AuditApi
import ru.moneyaudit.data.HttpClients
import ru.moneyaudit.data.KtorAuditClient
import ru.moneyaudit.data.mock.MockBackend

/**
 * Composition root. UI получает зависимости параметрами и не знает про DI-контейнер.
 */
class AppGraph(
    val appInfo: AppInfo,
    val store: Store<AuditState, AuditAction, AuditEffect>,
    val tracker: EventTracker,
    val eventSink: InMemoryEventSink,
    private val coordinator: AuditCoordinator,
) {
    private var started = false

    fun start() {
        if (started) return
        started = true
        coordinator.start()
        store.dispatch(AuditAction.AppOpened)
    }

    fun dispatch(action: AuditAction) {
        store.dispatch(action)
    }

    fun stop() {
        coordinator.stop()
    }
}

fun appModule(appInfo: AppInfo) = org.koin.dsl.module {
    single { appInfo }
    single<AppClock> { SystemClock }
    single<IdGenerator> { HashingIdGenerator(get()) }
    single { KillSwitchHolder() }
    single { ru.moneyaudit.core.AppScope() }

    single { MockBackend(profile = appInfo.mockProfile, forceVariant = appInfo.forceVariant) }
    single { HttpClients.forEngine(engine = get<MockBackend>().engine, appInfo = appInfo) }
    single<AuditApi> { KtorAuditClient(http = get()) }

    single { ExperimentService(api = get<AuditApi>(), killSwitch = get<KillSwitchHolder>().current) }

    single<InMemoryEventSink> { InMemoryEventSink() }
    single<EventSink> { get<InMemoryEventSink>() }
    single<EventTracker> {
        BufferedEventTracker(
            clock = get<AppClock>(),
            commons = CommonAttributes(
                installId = appInfo.installId,
                sessionId = appInfo.sessionId,
                appVersion = appInfo.appVersion,
                platform = appInfo.platform,
                locale = appInfo.locale,
                variant = null,
            ),
            sinks = listOf(get<InMemoryEventSink>()),
        )
    }

    single { AuditReducer(clock = get<AppClock>(), ids = get<IdGenerator>()) }
    single<Store<AuditState, AuditAction, AuditEffect>> {
        val reducer = get<AuditReducer>()
        DefaultStore(
            initial = AuditState.initial(installId = appInfo.installId),
            reducer = { state, action -> reducer.reduce(state, action) },
        )
    }

    single {
        AuditCoordinator(
            store = get<Store<AuditState, AuditAction, AuditEffect>>(),
            api = get<AuditApi>(),
            experiments = get<ExperimentService>(),
            tracker = get<EventTracker>(),
            scope = get<ru.moneyaudit.core.AppScope>().scope,
        )
    }

    single {
        AppGraph(
            appInfo = get(),
            store = get<Store<AuditState, AuditAction, AuditEffect>>(),
            tracker = get<EventTracker>(),
            eventSink = get<InMemoryEventSink>(),
            coordinator = get(),
        )
    }
}

/** Kill switch должен быть доступен из DI, но меняться — только явно. */
class KillSwitchHolder(initial: KillSwitch = DefaultKillSwitch()) {
    var current: KillSwitch = initial
        private set
}
