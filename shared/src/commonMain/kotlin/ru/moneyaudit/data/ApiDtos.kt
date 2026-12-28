package ru.moneyaudit.data

import kotlinx.serialization.Serializable

/**
 * Контракт API, соответствующий docs/02-api-changelog.md.
 * Все новые поля опциональны и имеют default: сервер может их не отдать на старых клиентах.
 */
@Serializable
data class SessionRequest(
    val installId: String,
    val anonymous: Boolean = true,
)

@Serializable
data class ExperimentAssignmentDto(
    val experimentId: String,
    val variant: String,
    val layer: String = "onboarding",
)

@Serializable
data class FlagsDto(
    val quickAuditEnabled: Boolean = true,
)

@Serializable
data class SessionResponse(
    val sessionId: String,
    val installId: String,
    val experiments: List<ExperimentAssignmentDto> = emptyList(),
    val flags: FlagsDto = FlagsDto(),
)

@Serializable
data class AnswerDto(
    val questionId: String,
    val optionId: String,
    val category: String,
)

@Serializable
data class QuickAuditRequest(
    val installId: String,
    val answers: List<AnswerDto>,
)

@Serializable
data class RecurringDto(
    val id: String,
    val name: String,
    val providerHint: String = "",
    val monthlyRub: Long,
    val confidence: String = "low",
    val category: String = "other",
)

@Serializable
data class QuickAuditResponse(
    val auditId: String,
    val recurring: List<RecurringDto> = emptyList(),
    val monthlyTotalRub: Long = 0,
    val yearlyTotalRub: Long = 0,
    val currency: String = "RUB",
)

@Serializable
data class BankLinkRequest(
    val bankCode: String,
    val entryPoint: String,
)

@Serializable
data class BankLinkResponse(
    val connectionId: String,
    val status: String = "pending",
    val syncEtaHours: Int = 24,
)

@Serializable
data class OnboardingQuestionsResponse(
    val questions: List<QuestionDto>,
)

@Serializable
data class QuestionDto(
    val id: String,
    val title: String,
    val options: List<OptionDto>,
    val multiSelect: Boolean = true,
)

@Serializable
data class OptionDto(
    val id: String,
    val label: String,
    val category: String,
)
