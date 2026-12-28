package ru.moneyaudit.audit

import ru.moneyaudit.ab.Assignment
import ru.moneyaudit.ab.AssignmentSource
import ru.moneyaudit.ab.Variant
import ru.moneyaudit.analytics.AnalyticsEvent
import ru.moneyaudit.data.QuickAuditRequest
import ru.moneyaudit.domain.AuditAnswer
import ru.moneyaudit.domain.AuditQuestion
import ru.moneyaudit.domain.AuditResult
import ru.moneyaudit.domain.FailureReason

enum class ScreenStep(val wire: String) {
    Welcome("welcome"),
    QuickAudit("quick_audit"),
    Insight("insight"),
    ConnectBank("connect_bank"),
    SyncPending("sync_pending"),
    ;

    companion object {
        fun fromWire(value: String): ScreenStep = entries.firstOrNull { it.wire == value } ?: Welcome
    }
}

enum class FlowPhase { Initial, Loading, Ready, EmptyResult, Error, Offline }

data class AuditState(
    val step: ScreenStep,
    val phase: FlowPhase,
    val installId: String,
    val variant: Variant?,
    val assignmentSource: AssignmentSource?,
    val questions: List<AuditQuestion>,
    val questionIndex: Int,
    val answers: List<AuditAnswer>,
    val auditAttemptId: String?,
    val result: AuditResult?,
    val confirmedChargeIds: Set<String>,
    val rejectedChargeIds: Set<String>,
    val installOpenedAtMs: Long,
    val auditStartedAtMs: Long?,
    val insightLogged: Boolean,
    val auditStartedLogged: Boolean,
    val connectEntryPoint: String?,
    val failure: FailureReason?,
) {
    /** Текущий вопрос мультишагового экрана аудита. */
    fun currentQuestion(): AuditQuestion? = questions.getOrNull(questionIndex)

    /** Отвечен ли текущий вопрос хотя бы одним вариантом. */
    fun currentQuestionAnswered(): Boolean {
        val question = currentQuestion() ?: return false
        return answers.any { it.questionId == question.id }
    }

    /** Сервер требует ответы на все три вопроса (docs/02): без этого аудит не отправляется. */
    fun allQuestionsAnswered(): Boolean =
        questions.isNotEmpty() && questions.all { question -> answers.any { it.questionId == question.id } }

    fun answeredQuestionCount(): Int = answers.map { it.questionId }.toSet().size

    /**
     * Что пользователь видит в крупной цифре: кандидаты, не отмеченные «Не моё».
     * «Не моё» — это отзыв о кандидате, и цифра обязана ему соответствовать.
     */
    fun visibleCharges(): List<ru.moneyaudit.domain.RecurringCharge> =
        result?.charges.orEmpty().filterNot { it.id in rejectedChargeIds }

    fun visibleMonthlyRub(): Long = visibleCharges().sumOf { it.monthlyRub }

    fun visibleYearlyRub(): Long = visibleMonthlyRub() * 12

    companion object {
        fun initial(installId: String) = AuditState(
            step = ScreenStep.Welcome,
            phase = FlowPhase.Initial,
            installId = installId,
            variant = null,
            assignmentSource = null,
            questions = emptyList(),
            questionIndex = 0,
            answers = emptyList(),
            auditAttemptId = null,
            result = null,
            confirmedChargeIds = emptySet(),
            rejectedChargeIds = emptySet(),
            installOpenedAtMs = 0L,
            auditStartedAtMs = null,
            insightLogged = false,
            auditStartedLogged = false,
            connectEntryPoint = null,
            failure = null,
        )
    }
}

sealed interface AuditAction {
    data object AppOpened : AuditAction
    data object FlowStarted : AuditAction
    data class VariantAssigned(val assignment: Assignment) : AuditAction
    data class QuestionsReceived(val questions: List<AuditQuestion>) : AuditAction
    /** Мультивыбор: повторный тап по отмеченной плитке снимает ответ. */
    data class AnswerSelected(val questionId: String, val optionId: String, val category: ru.moneyaudit.domain.SpendCategory) : AuditAction
    data object QuestionAdvanced : AuditAction
    data object AuditSubmitted : AuditAction
    data class AuditReceived(val result: AuditResult) : AuditAction
    data class AuditRejected(val reason: FailureReason) : AuditAction
    data object AuditRetry : AuditAction
    data class ChargeConfirmed(val chargeId: String) : AuditAction
    data class ChargeDismissed(val chargeId: String) : AuditAction
    data object InsightShown : AuditAction
    data object ConnectBankRequested : AuditAction
    data object ConnectLaterRequested : AuditAction
    data class BankSelected(val bankCode: String) : AuditAction
    data class BankConnected(val bankCode: String) : AuditAction
    data class BankConnectFailed(val bankCode: String, val reason: String) : AuditAction
    data object SyncAcknowledged : AuditAction
}

sealed interface AuditEffect {
    data object RequestAssignment : AuditEffect
    data object RequestQuestions : AuditEffect
    data class RunAudit(val request: QuickAuditRequest, val idempotencyKey: String) : AuditEffect
    data class Track(val event: AnalyticsEvent) : AuditEffect
    data class RequestBankLink(val bankCode: String) : AuditEffect
}
