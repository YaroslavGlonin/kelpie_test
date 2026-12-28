package ru.moneyaudit.data.mock

import ru.moneyaudit.audit.Copy
import ru.moneyaudit.data.AnswerDto
import ru.moneyaudit.data.QuickAuditResponse
import ru.moneyaudit.data.RecurringDto
import ru.moneyaudit.domain.Confidence
import ru.moneyaudit.domain.SpendCategory

/**
 * Серверное правило рекуррентности в одном месте: ответы на вопросы -> кандидаты подписок.
 * Одно и то же правило используют мок-сервер (MockBackend) и testkit (RecordingApi),
 * чтобы «1 240 ₽ и три подписки» можно было получить настоящими ответами, а не фикстурой.
 *
 * Категория ответа совпадает с категорией кандидата: «Кино и музыка» -> Кино+ (media),
 * «Доставка» -> Доставка (delivery). usage-ответы (u_*) и «Прочее» кандидатов не порождают.
 */
object RecurringCatalog {

    fun candidatesFor(optionId: String): List<RecurringDto> = when (optionId) {
        "o_media" -> listOf(recurring("c_kino", Copy.ChargeCinema, "кино.plus", 599, Confidence.High, SpendCategory.Media))
        "o_cloud" -> listOf(recurring("c_cloud", Copy.ChargeCloud, "cloud.ru", 149, Confidence.High, SpendCategory.Cloud))
        "o_delivery" -> listOf(recurring("c_delivery", Copy.ChargeDelivery, "market.delivery", 492, Confidence.Medium, SpendCategory.Delivery))
        "o_transport" -> listOf(recurring("c_taxi", Copy.ChargeTaxi, "taxi", 640, Confidence.Low, SpendCategory.Transport))
        "o_apps" -> listOf(recurring("c_apps", Copy.ChargeApps, "store.apps", 259, Confidence.Medium, SpendCategory.SubscriptionsApps))
        else -> emptyList()
    }

    /** Сумма — всегда сумма кандидатов, никогда независимое число. */
    fun auditFor(answers: List<AnswerDto>, auditId: String): QuickAuditResponse {
        val candidates = answers.flatMap { answer -> candidatesFor(answer.optionId) }
        val monthlyTotal = candidates.sumOf { it.monthlyRub }
        return QuickAuditResponse(
            auditId = auditId,
            recurring = candidates,
            monthlyTotalRub = monthlyTotal,
            yearlyTotalRub = monthlyTotal * 12,
            currency = "RUB",
        )
    }

    private fun recurring(
        id: String,
        name: String,
        providerHint: String,
        monthlyRub: Long,
        confidence: Confidence,
        category: SpendCategory,
    ) = RecurringDto(
        id = id,
        name = name,
        providerHint = providerHint,
        monthlyRub = monthlyRub,
        confidence = confidence.wire,
        category = category.wire,
    )
}
