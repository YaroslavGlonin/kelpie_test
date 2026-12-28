package ru.moneyaudit.audit

import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import ru.moneyaudit.ab.AssignmentSource
import ru.moneyaudit.ab.EXPERIMENT_ID
import ru.moneyaudit.ab.KillSwitch
import ru.moneyaudit.ab.Variant
import ru.moneyaudit.data.AuditApiException
import ru.moneyaudit.domain.FailureReason
import ru.moneyaudit.domain.Money
import ru.moneyaudit.domain.SpendCategory
import ru.moneyaudit.testkit.FlowHarness
import ru.moneyaudit.testkit.RecordingApi

private val CLOSED_SWITCH = object : KillSwitch {
    override fun isOpen(): Boolean = false
}

private val OPEN_SWITCH = object : KillSwitch {
    override fun isOpen(): Boolean = true
}

/**
 * Сквозные сценарии UDF-цикла: действия -> эффекты -> внешний мир -> действия.
 * Здесь проверяется то, что видит пользователь и что попадёт в аналитику эксперимента.
 *
 * Ответы во всех тестах — как в реальном UI: мультивыбор по плиткам, три вопроса,
 * кнопка «Посчитать» только когда отвечены все три (контракт docs/02).
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class AuditFlowTest {

    private fun FlowHarness.answerAllThree() {
        dispatch(AuditAction.AnswerSelected("q1_recurring", "o_media", SpendCategory.Media))
        dispatch(AuditAction.AnswerSelected("q1_recurring", "o_cloud", SpendCategory.Cloud))
        dispatch(AuditAction.AnswerSelected("q1_recurring", "o_delivery", SpendCategory.Delivery))
        dispatch(AuditAction.AnswerSelected("q2_extra", "o_other", SpendCategory.Other))
        dispatch(AuditAction.AnswerSelected("q3_usage", "u_half", SpendCategory.Other))
    }

    @Test
    fun `candidate flow produces the first useful result and the full event chain`() = runTest {
        val harness = FlowHarness(scope = this, settle = { advanceUntilIdle() }, api = RecordingApi(variant = Variant.Candidate), killSwitch = CLOSED_SWITCH)
        harness.start()

        assertEquals(ScreenStep.Welcome, harness.state().step)
        assertEquals(3, harness.state().questions.size)

        harness.dispatch(AuditAction.FlowStarted)
        assertEquals(ScreenStep.QuickAudit, harness.state().step)

        // 599 + 149 + 492: ровно те кандидаты, которые сервер выводит из отмеченных категорий.
        harness.answerAllThree()
        harness.dispatch(AuditAction.AuditSubmitted)

        assertEquals(ScreenStep.Insight, harness.state().step)
        assertEquals(FlowPhase.Ready, harness.state().phase)
        assertEquals(1_240L, harness.state().result?.monthlyTotalRub)
        assertEquals(3, harness.state().result?.charges?.size)
        assertEquals(listOf("audit-1"), harness.api.idempotencyKeys)

        assertEquals(
            listOf(
                "install_opened",
                "experiment_assigned",
                "audit_started",
                "audit_completed",
            ),
            harness.eventNames(),
        )
        assertEquals("B", harness.variant())
        harness.stop()
    }

    @Test
    fun `useful_insight_viewed is the primary metric and it fires once with a band, not a raw sum`() = runTest {
        val harness = FlowHarness(scope = this, settle = { advanceUntilIdle() }, api = RecordingApi(variant = Variant.Candidate), killSwitch = CLOSED_SWITCH)
        harness.start()
        harness.dispatch(AuditAction.FlowStarted)
        harness.answerAllThree()
        harness.dispatch(AuditAction.AuditSubmitted)

        harness.dispatch(AuditAction.InsightShown)
        harness.dispatch(AuditAction.InsightShown)

        assertEquals(1, harness.eventNames().count { it == "insight_viewed" })
        assertEquals(1, harness.eventNames().count { it == "useful_insight_viewed" })
        val props = harness.eventProperties("useful_insight_viewed")
        assertEquals("500_1500", props["monthly_total_band"])
        assertEquals("3", props["candidates_count"])
        assertNotNull(props["elapsed_since_install_ms"])
        harness.stop()
    }

    @Test
    fun `time to value is measured on the primary metric, not asserted by hope`() = runTest {
        val harness = FlowHarness(scope = this, settle = { advanceUntilIdle() }, api = RecordingApi(variant = Variant.Candidate), killSwitch = CLOSED_SWITCH)
        harness.start()

        // Тестовое время идёт виртуально: задержки сети в мок-клиенте нулевые,
        // поэтому верхняя граница TTV — это сумма шагов пользователя, а не случайность.
        harness.clock.advance(18_000L)
        harness.dispatch(AuditAction.FlowStarted)
        harness.clock.advance(30_000L)
        harness.answerAllThree()
        harness.dispatch(AuditAction.AuditSubmitted)
        harness.dispatch(AuditAction.InsightShown)

        val elapsedMs = harness.eventProperties("useful_insight_viewed").getValue("elapsed_since_install_ms").toLong()
        // 10 минут — окно валидации измерения TTV (docs/01), а не обещание пользователю.
        assertTrue(elapsedMs <= 10 * 60 * 1000L, "TTV must stay inside the 10 minute measurement window")
        harness.stop()
    }

    @Test
    fun `empty result shows the insight screen but is not a useful insight`() = runTest {
        val harness = FlowHarness(
            scope = this, settle = { advanceUntilIdle() },
            api = RecordingApi(variant = Variant.Candidate, emptyResult = true),
            killSwitch = CLOSED_SWITCH,
        )
        harness.start()
        harness.dispatch(AuditAction.FlowStarted)
        harness.answerAllThree()
        harness.dispatch(AuditAction.AuditSubmitted)
        harness.dispatch(AuditAction.InsightShown)

        assertEquals(FlowPhase.EmptyResult, harness.state().phase)
        assertEquals("lt_500", harness.eventProperties("insight_viewed").getValue("monthly_total_band"))
        // Пустой экран — факт показа, но не первичная метрика полезного результата.
        assertTrue("useful_insight_viewed" !in harness.eventNames())
        harness.stop()
    }

    @Test
    fun `audit is not sent until every question is answered`() = runTest {
        val harness = FlowHarness(scope = this, settle = { advanceUntilIdle() }, api = RecordingApi(variant = Variant.Candidate), killSwitch = CLOSED_SWITCH)
        harness.start()
        harness.dispatch(AuditAction.FlowStarted)
        harness.dispatch(AuditAction.AnswerSelected("q1_recurring", "o_media", SpendCategory.Media))

        // UI gate держит кнопку, reducer страхует контракт: на сервер с неполными ответами не уходим.
        harness.dispatch(AuditAction.AuditSubmitted)
        assertEquals(FlowPhase.Initial, harness.state().phase)
        assertEquals(emptyList<String>(), harness.api.idempotencyKeys)

        harness.answerAllThree()
        harness.dispatch(AuditAction.AuditSubmitted)
        assertEquals(ScreenStep.Insight, harness.state().step)
        harness.stop()
    }

    @Test
    fun `control flow reaches insight only after bank connect and sync`() = runTest {
        val harness = FlowHarness(scope = this, settle = { advanceUntilIdle() }, api = RecordingApi(variant = Variant.Control), killSwitch = CLOSED_SWITCH)
        harness.start()

        assertEquals(ScreenStep.ConnectBank, harness.state().step)

        harness.dispatch(AuditAction.BankSelected("bank_1"))
        assertEquals(ScreenStep.SyncPending, harness.state().step)

        harness.dispatch(AuditAction.SyncAcknowledged)
        assertEquals(ScreenStep.Insight, harness.state().step)
        assertEquals(FlowPhase.EmptyResult, harness.state().phase)

        // Экран сам сообщает о показе — ровно так же, как это делает UI.
        harness.dispatch(AuditAction.InsightShown)

        assertEquals("A", harness.variant())
        // Guardrail считается успешным подключением: линк подтверждён, а не только начат.
        assertTrue(
            harness.eventNames().containsAll(
                listOf("account_connect_started", "account_connected", "insight_viewed"),
            ),
        )
        assertEquals(1, harness.api.bankLinks.size)
        harness.stop()
    }

    @Test
    fun `control flow time to value is dominated by the sync wait`() = runTest {
        val harness = FlowHarness(scope = this, settle = { advanceUntilIdle() }, api = RecordingApi(variant = Variant.Control), killSwitch = CLOSED_SWITCH)
        harness.start()
        harness.dispatch(AuditAction.BankSelected("bank_1"))

        // 24 часа синка — ровно та боль, ради которой существует гипотеза.
        harness.clock.advance(24L * 60L * 60_000L)
        harness.dispatch(AuditAction.SyncAcknowledged)
        harness.dispatch(AuditAction.InsightShown)

        val elapsedMs = harness.eventProperties("insight_viewed").getValue("elapsed_since_install_ms").toLong()
        assertTrue(elapsedMs >= 24L * 60L * 60_000L / 2)
        assertTrue(elapsedMs > 10 * 60 * 1000L)
        harness.stop()
    }

    @Test
    fun `failed audit is tracked and retry reuses the same idempotency key`() = runTest {
        val api = RecordingApi(variant = Variant.Candidate, failure = FailureReason.ServerError)
        val harness = FlowHarness(scope = this, settle = { advanceUntilIdle() }, api = api, killSwitch = CLOSED_SWITCH)
        harness.start()

        harness.dispatch(AuditAction.FlowStarted)
        harness.answerAllThree()
        harness.dispatch(AuditAction.AuditSubmitted)

        assertEquals(FlowPhase.Error, harness.state().phase)
        assertEquals(listOf("audit-1"), api.idempotencyKeys)

        api.failure = null
        harness.dispatch(AuditAction.AuditRetry)

        assertEquals(FlowPhase.Ready, harness.state().phase)
        assertEquals(listOf("audit-1", "audit-1"), api.idempotencyKeys)
        assertTrue(harness.eventNames().contains("audit_failed"))
        harness.stop()
    }

    @Test
    fun `offline keeps answers so the user does not lose progress`() = runTest {
        val api = RecordingApi(variant = Variant.Candidate, failure = FailureReason.Offline)
        val harness = FlowHarness(scope = this, settle = { advanceUntilIdle() }, api = api, killSwitch = CLOSED_SWITCH)
        harness.start()

        harness.dispatch(AuditAction.FlowStarted)
        harness.answerAllThree()
        harness.dispatch(AuditAction.AuditSubmitted)

        assertEquals(FlowPhase.Offline, harness.state().phase)
        assertEquals(5, harness.state().answers.size)
        assertEquals("offline", harness.eventProperties("audit_failed").getValue("reason"))
        harness.stop()
    }

    @Test
    fun `kill switch routes all traffic to control without a release`() = runTest {
        val harness = FlowHarness(
            scope = this, settle = { advanceUntilIdle() },
            api = RecordingApi(variant = Variant.Candidate),
            killSwitch = OPEN_SWITCH,
        )
        harness.start()

        assertEquals(Variant.Control, harness.state().variant)
        assertEquals(AssignmentSource.ServerDisabledByKillSwitch, harness.state().assignmentSource)
        assertEquals("kill_switch", harness.eventProperties("experiment_assigned").getValue("assignment_source"))
        harness.stop()
    }

    @Test
    fun `api failure during assignment degrades to control, never to an unknown variant`() = runTest {
        val api = object : RecordingApi(variant = Variant.Candidate) {
            override suspend fun startSession(installId: String) = throw AuditApiException(FailureReason.Offline, "offline")
        }
        val harness = FlowHarness(scope = this, settle = { advanceUntilIdle() }, api = api, killSwitch = CLOSED_SWITCH)
        harness.start()

        assertEquals(Variant.Control, harness.state().variant)
        assertEquals(AssignmentSource.ApiErrorFallback, harness.state().assignmentSource)
        assertEquals(ScreenStep.ConnectBank, harness.state().step)
        harness.stop()
    }

    @Test
    fun `assignment is sticky across repeated requests so a session cannot flip arms`() = runTest {
        val harness = FlowHarness(scope = this, settle = { advanceUntilIdle() }, api = RecordingApi(variant = Variant.Candidate), killSwitch = CLOSED_SWITCH)
        val first = harness.experiments.assignment("install-1")
        val second = harness.experiments.assignment("install-1")

        assertEquals(first.variant, second.variant)
        assertEquals(AssignmentSource.Server, first.source)
        assertEquals(AssignmentSource.Cached, second.source)
        assertEquals(1, harness.api.sessionInstallIds.size)
    }

    @Test
    fun `state is the only source of navigation`() = runTest {
        val harness = FlowHarness(scope = this, settle = { advanceUntilIdle() }, api = RecordingApi(variant = Variant.Candidate), killSwitch = CLOSED_SWITCH)

        // Навигацию наблюдаем только как проекцию state: экран выбирается из ScreenStep.
        val steps = mutableListOf<ScreenStep>()
        val collector = launch {
            harness.store.state.map { it.step }.distinctUntilChanged().collect { steps += it }
        }

        harness.start()
        assertEquals(listOf(ScreenStep.Welcome), steps)

        harness.dispatch(AuditAction.FlowStarted)
        assertEquals(listOf(ScreenStep.Welcome, ScreenStep.QuickAudit), steps)

        harness.answerAllThree()
        harness.dispatch(AuditAction.AuditSubmitted)

        assertEquals(listOf(ScreenStep.Welcome, ScreenStep.QuickAudit, ScreenStep.Insight), steps)
        assertTrue(harness.state().answers.isNotEmpty())
        collector.cancel()
        harness.stop()
    }

    @Test
    fun `experiment id and money formatting are stable contracts`() = runTest {
        assertEquals("exp_2026_12_first_value_quick_audit", EXPERIMENT_ID)
        assertEquals("1 240 ₽", Money.rub(1_240L))
        assertEquals("14 880 ₽", Money.rub(14_880L))
        assertEquals("1 000 000 ₽", Money.rub(1_000_000L))
    }
}
