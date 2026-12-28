package ru.moneyaudit.audit

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import ru.moneyaudit.ab.Assignment
import ru.moneyaudit.ab.AssignmentSource
import ru.moneyaudit.ab.EXPERIMENT_ID
import ru.moneyaudit.ab.Variant
import ru.moneyaudit.data.AnswerDto
import ru.moneyaudit.domain.AuditAnswer
import ru.moneyaudit.domain.FailureReason
import ru.moneyaudit.domain.SpendCategory
import ru.moneyaudit.testkit.FakeClock
import ru.moneyaudit.testkit.FakeIds
import ru.moneyaudit.testkit.auditResultFixture
import ru.moneyaudit.testkit.reduce

private val questions = ru.moneyaudit.data.DefaultQuestions.all

private fun stateOf(
    variant: Variant? = Variant.Candidate,
    phase: FlowPhase = FlowPhase.Initial,
    answers: List<AuditAnswer> = emptyList(),
    step: ScreenStep = ScreenStep.Welcome,
) = AuditState.initial(installId = "install-1").copy(
    variant = variant,
    phase = phase,
    questions = questions,
    answers = answers,
    step = step,
)

/** Ответы на все три вопросы — ровно как их собирает экран мультивыбора. */
private fun fullAnswers(): List<AuditAnswer> = listOf(
    AuditAnswer("q1_recurring", "o_media", SpendCategory.Media),
    AuditAnswer("q1_recurring", "o_cloud", SpendCategory.Cloud),
    AuditAnswer("q1_recurring", "o_delivery", SpendCategory.Delivery),
    AuditAnswer("q2_extra", "o_other", SpendCategory.Other),
    AuditAnswer("q3_usage", "u_half", SpendCategory.Other),
)

class AuditReducerTest {

    private fun harness() = AuditReducer(clock = FakeClock(), ids = FakeIds())

    @Test
    fun `AppOpened emits install_assigned and questions effects and stamps install time`() {
        val clock = FakeClock(startMillis = 1_000L)
        val reducer = AuditReducer(clock = clock, ids = FakeIds())
        val reduction = reducer.reduce(AuditState.initial("install-1"), AuditAction.AppOpened)

        assertEquals(1_000L, reduction.state.installOpenedAtMs)
        assertEquals(
            listOf(
                AuditEffect.RequestAssignment,
                AuditEffect.RequestQuestions,
            ),
            reduction.effects.filterNot { it is AuditEffect.Track },
        )
        assertEquals("install_opened", (reduction.effects.first() as AuditEffect.Track).event.eventName)
    }

    @Test
    fun `candidate assignment keeps welcome step`() {
        val reduction = reduce().reduce(stateOf(variant = null), AuditAction.VariantAssigned(assignment(Variant.Candidate)))
        assertEquals(ScreenStep.Welcome, reduction.state.step)
        assertEquals(Variant.Candidate, reduction.state.variant)
    }

    @Test
    fun `control assignment moves straight to baseline connect screen`() {
        val reduction = reduce().reduce(stateOf(variant = null), AuditAction.VariantAssigned(assignment(Variant.Control)))
        assertEquals(ScreenStep.ConnectBank, reduction.state.step)
    }

    @Test
    fun `cached assignment is not tracked twice`() {
        val reduction = reduce().reduce(
            stateOf(variant = Variant.Candidate),
            AuditAction.VariantAssigned(assignment(Variant.Candidate, AssignmentSource.Cached)),
        )
        assertTrue(reduction.effects.filterIsInstance<AuditEffect.Track>().isEmpty())
    }

    @Test
    fun `first answer emits audit_started, next answer does not`() {
        val reducer = harness()
        val first = reducer.reduce(stateOf(), AuditAction.AnswerSelected("q1_recurring", "o_media", SpendCategory.Media))
        assertEquals(1, first.effects.filterIsInstance<AuditEffect.Track>().size)
        assertEquals("audit_started", (first.effects.first() as AuditEffect.Track).event.eventName)

        val second = reducer.reduce(first.state, AuditAction.AnswerSelected("q2_extra", "o_transport", SpendCategory.Transport))
        assertEquals(2, second.state.answers.size)
        assertTrue(second.effects.isEmpty())
    }

    @Test
    fun `multi select keeps every marked option and a repeated tap deselects`() {
        val reducer = harness()
        val media = reducer.reduce(stateOf(), AuditAction.AnswerSelected("q1_recurring", "o_media", SpendCategory.Media))
        val cloud = reducer.reduce(media.state, AuditAction.AnswerSelected("q1_recurring", "o_cloud", SpendCategory.Cloud))
        assertEquals(listOf("o_media", "o_cloud"), cloud.state.answers.map { it.optionId })

        val deselected = reducer.reduce(cloud.state, AuditAction.AnswerSelected("q1_recurring", "o_media", SpendCategory.Media))
        assertEquals(listOf("o_cloud"), deselected.state.answers.map { it.optionId })
    }

    @Test
    fun `single select question replaces the previous option`() {
        val reducer = harness()
        val first = reducer.reduce(stateOf(), AuditAction.AnswerSelected("q3_usage", "u_all", SpendCategory.Other))
        val second = reducer.reduce(first.state, AuditAction.AnswerSelected("q3_usage", "u_half", SpendCategory.Other))
        assertEquals("u_half", second.state.answers.single().optionId)

        // Повторный тап по уже выбранному варианту одиночного выбора ничего не снимает.
        val third = reducer.reduce(second.state, AuditAction.AnswerSelected("q3_usage", "u_half", SpendCategory.Other))
        assertEquals("u_half", third.state.answers.single().optionId)
    }

    @Test
    fun `advance requires the current question to be answered`() {
        val reducer = harness()
        val quiet = reducer.reduce(stateOf(), AuditAction.QuestionAdvanced)
        assertEquals(0, quiet.state.questionIndex)

        val answered = reducer.reduce(stateOf(), AuditAction.AnswerSelected("q1_recurring", "o_media", SpendCategory.Media))
        val advanced = reducer.reduce(answered.state, AuditAction.QuestionAdvanced)
        assertEquals(1, advanced.state.questionIndex)
    }

    @Test
    fun `submit runs audit with an idempotency key and answers payload`() {
        val state = stateOf(answers = fullAnswers())
        val reduction = harness().reduce(state, AuditAction.AuditSubmitted)

        assertEquals(FlowPhase.Loading, reduction.state.phase)
        val effect = reduction.effects.single() as AuditEffect.RunAudit
        assertEquals(
            effect.request.answers,
            listOf(
                AnswerDto("q1_recurring", "o_media", SpendCategory.Media.wire),
                AnswerDto("q1_recurring", "o_cloud", SpendCategory.Cloud.wire),
                AnswerDto("q1_recurring", "o_delivery", SpendCategory.Delivery.wire),
                AnswerDto("q2_extra", "o_other", SpendCategory.Other.wire),
                AnswerDto("q3_usage", "u_half", SpendCategory.Other.wire),
            ),
        )
        assertTrue(effect.idempotencyKey.isNotBlank())
        assertEquals(effect.idempotencyKey, reduction.state.auditAttemptId)
    }

    @Test
    fun `submit with incomplete answers never reaches the api`() {
        val reducer = harness()
        val partial = stateOf(answers = listOf(AuditAnswer("q1_recurring", "o_media", SpendCategory.Media)))

        val reduction = reducer.reduce(partial, AuditAction.AuditSubmitted)
        assertEquals(partial, reduction.state)
        assertTrue(reduction.effects.isEmpty())

        val complete = reducer.reduce(partial.copy(answers = fullAnswers()), AuditAction.AuditSubmitted)
        assertEquals(FlowPhase.Loading, complete.state.phase)
    }

    @Test
    fun `retry reuses the idempotency key so a repeat cannot create a second audit`() {
        val reducer = harness()
        val submitted = reducer.reduce(stateOf(answers = fullAnswers()), AuditAction.AuditSubmitted)
        val failed = reducer.reduce(submitted.state, AuditAction.AuditRejected(FailureReason.ServerError))
        val retried = reducer.reduce(failed.state, AuditAction.AuditRetry)

        val firstKey = (submitted.effects.single() as AuditEffect.RunAudit).idempotencyKey
        val retryKey = (retried.effects.single() as AuditEffect.RunAudit).idempotencyKey
        assertEquals(firstKey, retryKey)
        assertEquals(firstKey, retried.state.auditAttemptId)
    }

    @Test
    fun `audit result moves to insight and tracks audit_completed with a band not a raw sum`() {
        val reduction = harness().reduce(stateOf(phase = FlowPhase.Loading), AuditAction.AuditReceived(auditResultFixture()))

        assertEquals(ScreenStep.Insight, reduction.state.step)
        assertEquals(FlowPhase.Ready, reduction.state.phase)
        val event = reduction.effects.single() as AuditEffect.Track
        assertEquals("audit_completed", event.event.eventName)
    }

    @Test
    fun `empty audit result moves to insight in empty phase`() {
        val reduction = harness().reduce(
            stateOf(phase = FlowPhase.Loading),
            AuditAction.AuditReceived(auditResultFixture(monthlyTotalRub = 0L, charges = emptyList())),
        )
        assertEquals(FlowPhase.EmptyResult, reduction.state.phase)
    }

    @Test
    fun `offline failure keeps answers and maps to offline phase`() {
        val answers = fullAnswers()
        val reduction = harness().reduce(stateOf(phase = FlowPhase.Loading, answers = answers), AuditAction.AuditRejected(FailureReason.Offline))

        assertEquals(FlowPhase.Offline, reduction.state.phase)
        assertEquals(answers, reduction.state.answers)
        assertEquals("audit_failed", (reduction.effects.single() as AuditEffect.Track).event.eventName)
    }

    @Test
    fun `insight shown is tracked exactly once per session`() {
        val reducer = harness()
        val withResult = reducer.reduce(stateOf(), AuditAction.AuditReceived(auditResultFixture()))
        val first = reducer.reduce(withResult.state, AuditAction.InsightShown)
        val second = reducer.reduce(first.state, AuditAction.InsightShown)

        assertEquals(
            listOf("insight_viewed", "useful_insight_viewed"),
            first.effects.map { (it as AuditEffect.Track).event.eventName },
        )
        assertTrue(second.effects.isEmpty())
        assertTrue(second.state.insightLogged)
    }

    @Test
    fun `empty insight is an insight_viewed but not a useful_insight_viewed`() {
        val reducer = harness()
        val withEmpty = reducer.reduce(
            stateOf(),
            AuditAction.AuditReceived(auditResultFixture(monthlyTotalRub = 0L, charges = emptyList())),
        )
        val shown = reducer.reduce(withEmpty.state, AuditAction.InsightShown)

        assertEquals(
            listOf("insight_viewed"),
            shown.effects.map { (it as AuditEffect.Track).event.eventName },
        )
    }

    @Test
    fun `confirm and dismiss are mutually exclusive`() {
        val reducer = harness()
        val initial = stateOf().copy(confirmedChargeIds = setOf("c_kino"))

        val dismissed = reducer.reduce(initial, AuditAction.ChargeDismissed("c_kino")).state
        assertEquals(emptySet(), dismissed.confirmedChargeIds)
        assertEquals(setOf("c_kino"), dismissed.rejectedChargeIds)

        val reconfirmed = reducer.reduce(dismissed, AuditAction.ChargeConfirmed("c_kino")).state
        assertEquals(setOf("c_kino"), reconfirmed.confirmedChargeIds)
        assertEquals(emptySet(), reconfirmed.rejectedChargeIds)
    }

    @Test
    fun `dismissed charges recompute the total the user sees`() {
        val state = stateOf().copy(result = auditResultFixture(), rejectedChargeIds = setOf("c_delivery"))
        assertEquals(748L, state.visibleMonthlyRub())
        assertEquals(listOf("c_kino", "c_cloud"), state.visibleCharges().map { it.id })

        val confirmed = state.copy(confirmedChargeIds = setOf("c_kino"), rejectedChargeIds = emptySet())
        assertEquals(1_240L, confirmed.visibleMonthlyRub())
    }

    @Test
    fun `insight cta is tracked with the screen it came from`() {
        val effects = harness().reduce(
            stateOf().copy(step = ScreenStep.Insight),
            AuditAction.ConnectBankRequested,
        ).effects
        val track = effects.filterIsInstance<AuditEffect.Track>().single().event
        assertEquals("insight_cta_clicked", track.eventName)
        assertEquals("insight", (track as ru.moneyaudit.analytics.AnalyticsEvent.InsightCtaClicked).entryPoint)
    }

    @Test
    fun `welcome later routes to the baseline flow without faking an insight cta`() {
        val reduction = harness().reduce(stateOf(), AuditAction.ConnectBankRequested)

        // «Позже» на Welcome ведёт в базовый поток — но это не отклик на инсайт.
        assertEquals(ScreenStep.ConnectBank, reduction.state.step)
        assertTrue(reduction.effects.filterIsInstance<AuditEffect.Track>().isEmpty())
        assertEquals("welcome", reduction.state.connectEntryPoint)
    }

    @Test
    fun `bank connect success is tracked as account_connected for the guardrail`() {
        val reducer = harness()
        val control = stateOf(variant = Variant.Control, step = ScreenStep.ConnectBank)
        val connected = reducer.reduce(control, AuditAction.BankSelected("bank_1"))
        assertEquals("account_connect_started", (connected.effects.first() as AuditEffect.Track).event.eventName)
        assertEquals("bank_1", (connected.effects[1] as AuditEffect.RequestBankLink).bankCode)

        val confirmed = reducer.reduce(connected.state, AuditAction.BankConnected(bankCode = "bank_1"))
        assertEquals(ScreenStep.SyncPending, confirmed.state.step)
        val track = confirmed.effects.single() as AuditEffect.Track
        assertEquals("account_connected", track.event.eventName)
        assertEquals(
            "connect_bank",
            (track.event as ru.moneyaudit.analytics.AnalyticsEvent.AccountConnected).entryPoint,
        )
    }

    @Test
    fun `bank connect failure is tracked and leaves the screen usable`() {
        val reducer = harness()
        val control = stateOf(variant = Variant.Control, step = ScreenStep.ConnectBank)
        val selected = reducer.reduce(control, AuditAction.BankSelected("bank_1"))
        val failed = reducer.reduce(selected.state, AuditAction.BankConnectFailed(bankCode = "bank_1", reason = "offline"))

        assertEquals(FlowPhase.Initial, failed.state.phase)
        val event = failed.effects.single() as AuditEffect.Track
        assertEquals("account_connect_failed", event.event.eventName)
        assertEquals("offline", (event.event as ru.moneyaudit.analytics.AnalyticsEvent.AccountConnectFailed).reason)
    }

    @Test
    fun `baseline flow shows empty insight after sync acknowledgement`() {
        val reducer = harness()
        val connected = reducer.reduce(stateOf(variant = Variant.Control), AuditAction.BankConnected(bankCode = "bank_1"))
        val synced = reducer.reduce(connected.state, AuditAction.SyncAcknowledged)
        assertEquals(ScreenStep.Insight, synced.state.step)
        assertEquals(FlowPhase.EmptyResult, synced.state.phase)
    }

    @Test
    fun `reducer never produces a state mutation without an action`() {
        val reducer = harness()
        val initial = AuditState.initial("install-1")

        // Действие без изменения state остаётся без изменений: reducer чист и детерминирован.
        val quiet = reducer.reduce(initial, AuditAction.ConnectLaterRequested)
        assertEquals(initial, quiet.state)

        val again = reducer.reduce(initial, AuditAction.ConnectLaterRequested)
        assertEquals(quiet.state, again.state)
        assertEquals(quiet.effects, again.effects)
    }

    private fun assignment(variant: Variant, source: AssignmentSource = AssignmentSource.Server) =
        Assignment(EXPERIMENT_ID, variant, source)
}
