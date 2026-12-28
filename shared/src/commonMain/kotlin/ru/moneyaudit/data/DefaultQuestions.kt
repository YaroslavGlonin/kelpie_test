package ru.moneyaudit.data

import ru.moneyaudit.audit.Copy
import ru.moneyaudit.domain.AuditQuestion
import ru.moneyaudit.domain.QuestionOption
import ru.moneyaudit.domain.SpendCategory

/**
 * Вопросы онбординга приходят с сервера (POST /v1/onboarding/questions).
 * Фолбэк нужен, чтобы новый поток не падал в пустой экран при ошибке конфигурации.
 *
 * Категории вопросов совпадают с категорией кандидатов в правиле рекуррентности
 * (data/mock/RecurringCatalog.kt): «Кино и музыка» -> медиа-подписка, «Доставка» ->
 * доставка. Так заявленный результат воспроизводится настоящими тапами по плиткам.
 */
object DefaultQuestions {
    val all: List<AuditQuestion> = listOf(
        AuditQuestion(
            id = "q1_recurring",
            title = Copy.Question1,
            multiSelect = true,
            options = listOf(
                QuestionOption("o_media", Copy.OptionMedia, SpendCategory.Media),
                QuestionOption("o_cloud", Copy.OptionCloud, SpendCategory.Cloud),
                QuestionOption("o_apps", Copy.OptionApps, SpendCategory.SubscriptionsApps),
            ),
        ),
        AuditQuestion(
            id = "q2_extra",
            title = Copy.Question2,
            multiSelect = true,
            options = listOf(
                QuestionOption("o_delivery", Copy.OptionDelivery, SpendCategory.Delivery),
                QuestionOption("o_transport", Copy.OptionTransport, SpendCategory.Transport),
                QuestionOption("o_other", Copy.OptionOther, SpendCategory.Other),
            ),
        ),
        AuditQuestion(
            id = "q3_usage",
            title = Copy.Question3,
            multiSelect = false,
            options = listOf(
                QuestionOption("u_all", "Почти всем", SpendCategory.Other),
                QuestionOption("u_half", "Половиной", SpendCategory.Other),
                QuestionOption("u_none", "Почти ничем", SpendCategory.Other),
            ),
        ),
    )
}
