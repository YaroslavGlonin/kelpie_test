package ru.moneyaudit.audit

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import ru.moneyaudit.ab.ExperimentService
import ru.moneyaudit.analytics.EventTracker
import ru.moneyaudit.data.AuditApi
import ru.moneyaudit.data.AuditApiException
import ru.moneyaudit.data.BankLinkRequest
import ru.moneyaudit.data.DefaultQuestions
import ru.moneyaudit.data.toDomain
import ru.moneyaudit.core.Store
import ru.moneyaudit.domain.FailureReason

/**
 * Единственный потребитель effects: превращает эффект в вызов внешнего мира
 * и возвращает результат обратно как action. Замкнутый UDF-цикл.
 */
class AuditCoordinator(
    private val store: Store<AuditState, AuditAction, AuditEffect>,
    private val api: AuditApi,
    private val experiments: ExperimentService,
    private val tracker: EventTracker,
    private val scope: CoroutineScope,
) {
    private var job: Job? = null

    fun start() {
        if (job?.isActive == true) return
        job = scope.launch {
            store.effects.collect { effect -> handle(effect) }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
    }

    private suspend fun handle(effect: AuditEffect) {
        when (effect) {
            AuditEffect.RequestAssignment -> {
                val assignment = experiments.assignment(store.state.value.installId)
                tracker.attributeExperiment(assignment)
                store.dispatch(AuditAction.VariantAssigned(assignment))
            }

            AuditEffect.RequestQuestions -> {
                val questions = runCatching { api.onboardingQuestions(store.state.value.installId).toDomain() }
                    .getOrDefault(DefaultQuestions.all)
                store.dispatch(AuditAction.QuestionsReceived(questions))
            }

            is AuditEffect.RunAudit -> {
                val outcome = runCatching { api.quickAudit(effect.request, effect.idempotencyKey) }
                outcome.fold(
                    onSuccess = { response -> store.dispatch(AuditAction.AuditReceived(response.toDomain())) },
                    onFailure = { error ->
                        val reason = (error as? AuditApiException)?.reason ?: FailureReason.ServerError
                        store.dispatch(AuditAction.AuditRejected(reason))
                    },
                )
            }

            is AuditEffect.Track -> tracker.log(effect.event)

            is AuditEffect.RequestBankLink -> {
                runCatching { api.startBankLink(BankLinkRequest(bankCode = effect.bankCode, entryPoint = "onboarding")) }
                    .fold(
                        onSuccess = { store.dispatch(AuditAction.BankConnected(bankCode = effect.bankCode)) },
                        onFailure = { error ->
                            val reason = (error as? AuditApiException)?.reason?.wire ?: "server_error"
                            store.dispatch(AuditAction.BankConnectFailed(bankCode = effect.bankCode, reason = reason))
                        },
                    )
            }
        }
    }
}
