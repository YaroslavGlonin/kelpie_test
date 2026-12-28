package ru.moneyaudit.data

import ru.moneyaudit.domain.AuditQuestion
import ru.moneyaudit.domain.AuditResult
import ru.moneyaudit.domain.Confidence
import ru.moneyaudit.domain.QuestionOption
import ru.moneyaudit.domain.RecurringCharge
import ru.moneyaudit.domain.SpendCategory

/** DTO -> domain. Маппинг отдельно, чтобы смену контракта можно было тестировать отдельно от UI. */
fun QuickAuditResponse.toDomain(): AuditResult = AuditResult(
    auditId = auditId,
    charges = recurring.map { it.toDomain() },
    monthlyTotalRub = monthlyTotalRub,
    yearlyTotalRub = yearlyTotalRub,
    currency = currency,
)

fun RecurringDto.toDomain(): RecurringCharge = RecurringCharge(
    id = id,
    name = name,
    providerHint = providerHint,
    monthlyRub = monthlyRub,
    confidence = Confidence.fromWire(confidence),
    category = SpendCategory.fromWire(category),
)

fun OnboardingQuestionsResponse.toDomain(): List<AuditQuestion> = questions.map { question ->
    AuditQuestion(
        id = question.id,
        title = question.title,
        multiSelect = question.multiSelect,
        options = question.options.map { option ->
            QuestionOption(
                id = option.id,
                label = option.label,
                category = SpendCategory.fromWire(option.category),
            )
        },
    )
}
