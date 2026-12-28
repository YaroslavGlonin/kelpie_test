package ru.moneyaudit.testkit

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.runBlocking
import ru.moneyaudit.ab.Assignment
import ru.moneyaudit.ab.AssignmentSource
import ru.moneyaudit.ab.EXPERIMENT_ID
import ru.moneyaudit.ab.ExperimentService
import ru.moneyaudit.ab.KillSwitch
import ru.moneyaudit.ab.Variant
import ru.moneyaudit.analytics.CommonAttributes
import ru.moneyaudit.analytics.BufferedEventTracker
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
import ru.moneyaudit.data.AnswerDto
import ru.moneyaudit.data.AuditApi
import ru.moneyaudit.data.BankLinkRequest
import ru.moneyaudit.data.BankLinkResponse
import ru.moneyaudit.data.DefaultQuestions
import ru.moneyaudit.data.ExperimentAssignmentDto
import ru.moneyaudit.data.FlagsDto
import ru.moneyaudit.data.OnboardingQuestionsResponse
import ru.moneyaudit.data.OptionDto
import ru.moneyaudit.data.QuestionDto
import ru.moneyaudit.data.QuickAuditRequest
import ru.moneyaudit.data.QuickAuditResponse
import ru.moneyaudit.data.RecurringDto
import ru.moneyaudit.data.SessionResponse
import ru.moneyaudit.data.mock.RecurringCatalog
import ru.moneyaudit.domain.Confidence
import ru.moneyaudit.domain.FailureReason
import ru.moneyaudit.domain.SpendCategory

class FakeClock(startMillis: Long = 1_700_000_000_000L) : AppClock {
    private var millis: Long = startMillis
    override fun nowMillis(): Long = millis
    fun advance(deltaMs: Long) {
        millis += deltaMs
    }
}

class FakeIds : IdGenerator {
    private var counter = 0
    override fun next(prefix: String): String {
        counter += 1
        return "$prefix-$counter"
    }
}

/** Reducer с детерминированными часами и id: переходы можно читать как таблицу. */
fun reduce(
    clock: AppClock = FakeClock(),
    ids: IdGenerator = FakeIds(),
): AuditReducer = AuditReducer(clock = clock, ids = ids)

/** Мок-транспорт для unit-тестов: тот же контракт AuditApi, без сети. */
open class RecordingApi(
    var variant: Variant = Variant.Candidate,
    var quickAuditEnabled: Boolean = true,
    var failure: FailureReason? = null,
    var emptyResult: Boolean = false,
) : AuditApi {
    val sessionInstallIds: MutableList<String> = mutableListOf()
    val questionsInstallIds: MutableList<String> = mutableListOf()
    val auditRequests: MutableList<QuickAuditRequest> = mutableListOf()
    val idempotencyKeys: MutableList<String> = mutableListOf()
    val bankLinks: MutableList<String> = mutableListOf()

    override suspend fun startSession(installId: String): SessionResponse {
        sessionInstallIds += installId
        return SessionResponse(
            sessionId = "session-$installId",
            installId = installId,
            experiments = listOf(ExperimentAssignmentDto(EXPERIMENT_ID, variant.wire)),
            flags = FlagsDto(quickAuditEnabled = quickAuditEnabled),
        )
    }

    override suspend fun onboardingQuestions(installId: String): OnboardingQuestionsResponse {
        questionsInstallIds += installId
        return OnboardingQuestionsResponse(
            questions = DefaultQuestions.all.map { question ->
                QuestionDto(
                    id = question.id,
                    title = question.title,
                    multiSelect = question.multiSelect,
                    options = question.options.map { option ->
                        OptionDto(option.id, option.label, option.category.wire)
                    },
                )
            },
        )
    }

    override suspend fun quickAudit(request: QuickAuditRequest, idempotencyKey: String): QuickAuditResponse {
        auditRequests += request
        idempotencyKeys += idempotencyKey
        failure?.let { throw ru.moneyaudit.data.AuditApiException(it, "forced_failure") }
        if (emptyResult) return QuickAuditResponse(auditId = "audit-$idempotencyKey")
        // То же серверное правило, что у MockBackend: кандидаты и сумма выводятся из ответов.
        return RecurringCatalog.auditFor(request.answers, auditId = "audit-$idempotencyKey")
    }

    override suspend fun startBankLink(request: BankLinkRequest): BankLinkResponse {
        bankLinks += request.bankCode
        return BankLinkResponse(connectionId = "conn-${request.bankCode}")
    }
}

fun auditFixture(): QuickAuditResponse = QuickAuditResponse(
    auditId = "audit-fixture",
    recurring = listOf(
        RecurringDto("c_kino", "Кино+", "кино.plus", 599, Confidence.High.wire, SpendCategory.Media.wire),
        RecurringDto("c_cloud", "Облако", "cloud.ru", 149, Confidence.High.wire, SpendCategory.Cloud.wire),
        RecurringDto("c_delivery", "Доставка", "market.delivery", 492, Confidence.Medium.wire, SpendCategory.Delivery.wire),
    ),
    monthlyTotalRub = 1_240,
    yearlyTotalRub = 14_880,
)

fun auditResultFixture(
    charges: List<ru.moneyaudit.domain.RecurringCharge> = listOf(
        ru.moneyaudit.domain.RecurringCharge("c_kino", "Кино+", "кино.plus", 599, Confidence.High, SpendCategory.Media),
        ru.moneyaudit.domain.RecurringCharge("c_cloud", "Облако", "cloud.ru", 149, Confidence.High, SpendCategory.Cloud),
        ru.moneyaudit.domain.RecurringCharge("c_delivery", "Доставка", "market.delivery", 492, Confidence.Medium, SpendCategory.Delivery),
    ),
    monthlyTotalRub: Long = charges.sumOf { it.monthlyRub },
): ru.moneyaudit.domain.AuditResult = ru.moneyaudit.domain.AuditResult(
    auditId = "audit-fixture",
    charges = charges,
    monthlyTotalRub = monthlyTotalRub,
    yearlyTotalRub = monthlyTotalRub * 12,
    currency = "RUB",
)

fun answer(optionId: String, questionId: String = "q1_recurring", category: SpendCategory = SpendCategory.Other) =
    AnswerDto(questionId, optionId, category.wire)

/** UDF-граф без DI и без TestScope: reducer + store + coordinator + записи событий. */
class FlowHarness(
    val clock: FakeClock = FakeClock(),
    val api: RecordingApi = RecordingApi(),
    val installId: String = "install-1",
    val scope: CoroutineScope,
    killSwitch: KillSwitch = object : KillSwitch {
        override fun isOpen(): Boolean = false
    },
    /** даёт корутинам координаатора договориться до проверки (в runTest: advanceUntilIdle) */
    val settle: () -> Unit = {},
) {
    val sink = InMemoryEventSink()
    private val tracker = BufferedEventTracker(
        clock = clock,
        commons = CommonAttributes(
            installId = installId,
            sessionId = "session-test",
            appVersion = "1.0.0",
            platform = "test",
            locale = "ru-RU",
            variant = null,
        ),
        sinks = listOf(sink),
    )
    private val reducer = AuditReducer(clock = clock, ids = FakeIds())
    val store: Store<AuditState, AuditAction, AuditEffect> = DefaultStore(
        initial = AuditState.initial(installId = installId),
        reducer = { state, action -> reducer.reduce(state, action) },
    )
    val experiments = ExperimentService(api = api, killSwitch = killSwitch)
    private val coordinator = AuditCoordinator(
        store = store,
        api = api,
        experiments = experiments,
        tracker = tracker,
        scope = scope,
    )

    fun start() {
        coordinator.start()
        store.dispatch(AuditAction.AppOpened)
        settle()
    }

    /** runTest требует завершённости корутин: цикл эффектов нужно явно остановить. */
    fun stop() {
        coordinator.stop()
    }

    fun dispatch(action: AuditAction) {
        store.dispatch(action)
        // UDF-цикл замкнут через корутины координаатора: без усадки проверка увидит старый state.
        settle()
    }

    fun state(): AuditState = store.state.value
    fun eventNames(): List<String> = sink.names()
    fun eventProperties(eventName: String): Map<String, String> = sink.propertiesOf(eventName)
    fun variant(): String? = tracker.currentVariant()
    fun effectsFlow(): kotlinx.coroutines.flow.Flow<AuditEffect> = store.effects

    fun assignment(variant: Variant = api.variant) = Assignment(
        experimentId = EXPERIMENT_ID,
        variant = variant,
        source = AssignmentSource.Server,
    )
}

/** Помощник для suspend-вызовов в обычных (не runTest) тестах. */
fun blocking(block: suspend () -> Unit) = runBlocking { block() }
