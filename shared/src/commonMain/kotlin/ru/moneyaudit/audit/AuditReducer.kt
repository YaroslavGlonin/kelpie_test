package ru.moneyaudit.audit

import ru.moneyaudit.ab.AssignmentSource
import ru.moneyaudit.ab.Variant
import ru.moneyaudit.analytics.AnalyticsEvent
import ru.moneyaudit.core.AppClock
import ru.moneyaudit.core.IdGenerator
import ru.moneyaudit.core.Reduction
import ru.moneyaudit.data.AnswerDto
import ru.moneyaudit.data.QuickAuditRequest
import ru.moneyaudit.domain.AmountBand
import ru.moneyaudit.domain.AuditAnswer
import ru.moneyaudit.domain.AuditResult
import ru.moneyaudit.domain.FailureReason

/**
 * Чистая таблица переходов UDF: (state, action) -> (state, effects).
 * Никакой сети, аналитики и навигации внутри — только описание того, что должен сделать внешний мир.
 */
class AuditReducer(
    private val clock: AppClock,
    private val ids: IdGenerator,
) {

    fun reduce(state: AuditState, action: AuditAction): Reduction<AuditState, AuditEffect> = when (action) {

        AuditAction.AppOpened -> Reduction(
            state = state.copy(installOpenedAtMs = clock.nowMillis(), phase = FlowPhase.Initial),
            effects = listOf(
                AuditEffect.Track(AnalyticsEvent.InstallOpened(foregroundMs = 0L)),
                AuditEffect.RequestAssignment,
                AuditEffect.RequestQuestions,
            ),
        )

        AuditAction.FlowStarted -> Reduction(state = state.copy(step = ScreenStep.QuickAudit))

        is AuditAction.VariantAssigned -> {
            val effects = buildList {
                if (action.assignment.source != AssignmentSource.Cached) {
                    add(
                        AuditEffect.Track(
                            AnalyticsEvent.ExperimentAssigned(
                                experimentId = action.assignment.experimentId,
                                variant = action.assignment.variant.wire,
                                source = action.assignment.source.wire,
                                layer = action.assignment.layer,
                            ),
                        ),
                    )
                }
            }
            val step = if (action.assignment.variant == Variant.Candidate) state.step else ScreenStep.ConnectBank
            Reduction(
                state = state.copy(
                    variant = action.assignment.variant,
                    assignmentSource = action.assignment.source,
                    step = step,
                ),
                effects = effects,
            )
        }

        is AuditAction.QuestionsReceived -> Reduction(
            state = state.copy(questions = action.questions),
        )

        is AuditAction.AnswerSelected -> {
            val question = state.questions.find { it.id == action.questionId }
            val alreadySelected = state.answers.any { it.questionId == action.questionId && it.optionId == action.optionId }
            val answers = when {
                // Мультивыбор: повторный тап снимает отметку — экран чекбокс, а не радио.
                question == null || question.multiSelect ->
                    if (alreadySelected) state.answers.filterNot { it.questionId == action.questionId && it.optionId == action.optionId }
                    else state.answers + AuditAnswer(questionId = action.questionId, optionId = action.optionId, category = action.category)
                // Одиночный выбор (например «чем пользуетесь»): новый вариант заменяет прежний.
                alreadySelected -> state.answers
                else -> state.answers.filterNot { it.questionId == action.questionId } +
                    AuditAnswer(questionId = action.questionId, optionId = action.optionId, category = action.category)
            }
            val effects = if (!state.auditStartedLogged && answers.isNotEmpty()) {
                listOf(
                    AuditEffect.Track(
                        AnalyticsEvent.AuditStarted(
                            questionIndex = state.questionIndex,
                            answeredCount = answers.size,
                            entryPath = state.step.wire,
                        ),
                    ),
                )
            } else {
                emptyList()
            }
            Reduction(
                state = state.copy(answers = answers, auditStartedLogged = state.auditStartedLogged || effects.isNotEmpty()),
                effects = effects,
            )
        }

        AuditAction.QuestionAdvanced -> {
            if (!state.currentQuestionAnswered()) return Reduction(state = state)
            val nextIndex = (state.questionIndex + 1).coerceAtMost((state.questions.size - 1).coerceAtLeast(0))
            Reduction(state = state.copy(questionIndex = nextIndex))
        }

        AuditAction.AuditSubmitted -> {
            // Контракт (docs/02): аудит отправляется только когда отвечены все три вопроса.
            // UI блокирует кнопку, reducer страхует контракт повторно — 422 на сервер не уходит.
            if (!state.allQuestionsAnswered()) return Reduction(state = state)
            val attemptId = state.auditAttemptId ?: ids.next("audit")
            Reduction(
                state = state.copy(
                    phase = FlowPhase.Loading,
                    auditAttemptId = attemptId,
                    auditStartedAtMs = state.auditStartedAtMs ?: clock.nowMillis(),
                    step = ScreenStep.QuickAudit,
                    failure = null,
                ),
                effects = listOf(
                    AuditEffect.RunAudit(
                        request = QuickAuditRequest(
                            installId = state.installId,
                            answers = state.answers.map { AnswerDto(it.questionId, it.optionId, it.category.wire) },
                        ),
                        idempotencyKey = attemptId,
                    ),
                ),
            )
        }

        is AuditAction.AuditReceived -> {
            val phase = if (action.result.isEmpty) FlowPhase.EmptyResult else FlowPhase.Ready
            Reduction(
                state = state.copy(
                    step = ScreenStep.Insight,
                    phase = phase,
                    result = action.result,
                    failure = null,
                ),
                effects = listOf(
                    AuditEffect.Track(
                        AnalyticsEvent.AuditCompleted(
                            candidatesCount = action.result.charges.size,
                            monthlyTotalBand = AmountBand.of(action.result.monthlyTotalRub),
                            elapsedMs = elapsed(state.auditStartedAtMs),
                        ),
                    ),
                ),
            )
        }

        is AuditAction.AuditRejected -> Reduction(
            state = state.copy(
                phase = if (action.reason == FailureReason.Offline) FlowPhase.Offline else FlowPhase.Error,
                failure = action.reason,
            ),
            effects = listOf(
                AuditEffect.Track(
                    AnalyticsEvent.AuditFailed(
                        reason = action.reason.wire,
                        elapsedMs = elapsed(state.auditStartedAtMs),
                    ),
                ),
            ),
        )

        AuditAction.AuditRetry -> {
            val attemptId = state.auditAttemptId ?: ids.next("audit")
            Reduction(
                state = state.copy(phase = FlowPhase.Loading, auditAttemptId = attemptId, failure = null),
                effects = listOf(
                    AuditEffect.RunAudit(
                        request = QuickAuditRequest(
                            installId = state.installId,
                            answers = state.answers.map { AnswerDto(it.questionId, it.optionId, it.category.wire) },
                        ),
                        // Тот же ключ при повторе: повтор не должен создавать второй аудит.
                        idempotencyKey = attemptId,
                    ),
                ),
            )
        }

        is AuditAction.ChargeConfirmed -> Reduction(
            state = state.copy(
                confirmedChargeIds = state.confirmedChargeIds + action.chargeId,
                rejectedChargeIds = state.rejectedChargeIds - action.chargeId,
            ),
        )

        is AuditAction.ChargeDismissed -> Reduction(
            state = state.copy(
                rejectedChargeIds = state.rejectedChargeIds + action.chargeId,
                confirmedChargeIds = state.confirmedChargeIds - action.chargeId,
            ),
        )

        AuditAction.InsightShown -> {
            if (state.insightLogged) return Reduction(state = state)
            val result = state.result ?: emptyResult()
            val effects = buildList {
                add(
                    AuditEffect.Track(
                        AnalyticsEvent.InsightViewed(
                            candidatesCount = result.charges.size,
                            monthlyTotalBand = AmountBand.of(result.monthlyTotalRub),
                            elapsedSinceInstallMs = clock.nowMillis() - state.installOpenedAtMs,
                        ),
                    ),
                )
                // Первичная метрика — только полезный результат: сумма и хотя бы один кандидат.
                // Пустой инсайт остаётся фактом экрана (insight_viewed), но полезностью не считается.
                if (state.result != null && !state.result.isEmpty) {
                    add(
                        AuditEffect.Track(
                            AnalyticsEvent.UsefulInsightViewed(
                                candidatesCount = result.charges.size,
                                monthlyTotalBand = AmountBand.of(result.monthlyTotalRub),
                                elapsedSinceInstallMs = clock.nowMillis() - state.installOpenedAtMs,
                            ),
                        ),
                    )
                }
            }
            Reduction(state = state.copy(insightLogged = true), effects = effects)
        }

        AuditAction.ConnectBankRequested -> {
            // insight_cta_clicked — про CTA инсайта. «Позже» на Welcome — это отказ от пользы,
            // а не отклик на инсайт: оно ведёт в базовый поток и не трекится как инсайт-CTA.
            val effects = buildList {
                if (state.step == ScreenStep.Insight) {
                    add(
                        AuditEffect.Track(
                            AnalyticsEvent.InsightCtaClicked(cta = "connect_bank", entryPoint = state.step.wire),
                        ),
                    )
                }
            }
            Reduction(
                state = state.copy(step = ScreenStep.ConnectBank, connectEntryPoint = state.step.wire),
                effects = effects,
            )
        }

        AuditAction.ConnectLaterRequested -> Reduction(
            state = state,
            effects = listOf(
                AuditEffect.Track(
                    AnalyticsEvent.InsightCtaClicked(cta = "later", entryPoint = state.step.wire),
                ),
            ),
        )

        is AuditAction.BankSelected -> Reduction(
            state = state.copy(phase = FlowPhase.Loading),
            effects = listOf(
                AuditEffect.Track(
                    AnalyticsEvent.AccountConnectStarted(
                        entryPoint = state.connectEntryPoint ?: state.step.wire,
                        bankCode = action.bankCode,
                    ),
                ),
                AuditEffect.RequestBankLink(bankCode = action.bankCode),
            ),
        )

        is AuditAction.BankConnected -> Reduction(
            state = state.copy(step = ScreenStep.SyncPending, phase = FlowPhase.Initial),
            effects = listOf(
                AuditEffect.Track(
                    AnalyticsEvent.AccountConnected(
                        entryPoint = state.connectEntryPoint ?: state.step.wire,
                        bankCode = action.bankCode,
                    ),
                ),
            ),
        )

        is AuditAction.BankConnectFailed -> Reduction(
            state = state.copy(phase = FlowPhase.Initial),
            effects = listOf(
                AuditEffect.Track(
                    AnalyticsEvent.AccountConnectFailed(
                        entryPoint = state.connectEntryPoint ?: state.step.wire,
                        bankCode = action.bankCode,
                        reason = action.reason,
                    ),
                ),
            ),
        )

        AuditAction.SyncAcknowledged -> {
            val result = state.result ?: emptyResult()
            Reduction(
                state = state.copy(
                    step = ScreenStep.Insight,
                    phase = if (result.isEmpty) FlowPhase.EmptyResult else FlowPhase.Ready,
                    result = result,
                ),
            )
        }
    }

    private fun elapsed(startedAtMs: Long?): Long =
        if (startedAtMs == null) 0L else (clock.nowMillis() - startedAtMs).coerceAtLeast(0L)

    private fun emptyResult() = AuditResult(
        auditId = "none",
        charges = emptyList(),
        monthlyTotalRub = 0L,
        yearlyTotalRub = 0L,
        currency = "RUB",
    )
}
