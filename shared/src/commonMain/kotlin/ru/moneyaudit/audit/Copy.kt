package ru.moneyaudit.audit

/** Тексты — часть UX-прототипа и они тестируются вместе с экранами. */
object Copy {
    const val AppName = "Куда уходят деньги"

    const val WelcomeTitle = "За 40 секунд посчитаем, сколько уходит на подписки"
    const val WelcomeSubtitle = "Без подключения банка и без регистрации"
    const val WelcomeQuote = "Ты платишь подпискам больше, чем думаешь"
    const val WelcomeCta = "Посчитать"
    const val WelcomeSecondary = "Позже"

    const val AuditProgressCaption = "Вопрос %d из %d"
    const val AuditExplanation = "Считаем подпиской, если списание раз в месяц, одной суммой и одному получателю"

    const val InsightTitle = "Первый результат"
    const val InsightCaptionMonth = "в месяц"
    const val InsightCaptionYear = "%s в год · %d подписки"
    const val InsightEstimate = "Оценка примерная: типовые тарифы отмеченных категорий, а не точные списания с вашей карты"
    const val InsightEmptyValue = "0 ₽"
    const val InsightEmptyCaption = "пока нет данных"
    const val InsightEmptyBody = "Подключите банк — мы догоним историю и посчитаем расход"
    const val InsightDismissedBody = "Вы отметили, что это не ваши подписки. Подключите банк — проверим по реальным списаниям"
    const val InsightCtaConnect = "Подключить банк"
    const val InsightCtaLater = "Позже"
    const val InsightConfirmed = "Моя подписка"
    const val InsightRejected = "Не моё"

    const val ConnectTitle = "Подключить банк"
    const val ConnectBody = "Тестовый режим: реального подключения нет"
    const val ConnectCta = "Подключить"

    const val SyncTitle = "Ждём данные"
    const val SyncBody = "Синк занимает до 24 часов. Это текущий поток — именно в нём пользователь сутки не видит результат"
    const val SyncCta = "Показать, что уже известно"

    const val ErrorTitle = "Не удалось посчитать"
    const val ErrorRetry = "Повторить"

    const val OfflineTitle = "Нет сети"
    const val OfflineBody = "Ответы сохранены, посчитаем, как только появится сеть"

    const val Question1 = "За что из этого вы платите каждый месяц?"
    const val Question2 = "Что ещё повторяется каждый месяц?"
    const val Question3 = "Чем из этого вы пользуетесь по факту?"
    const val OptionMedia = "Кино и музыка"
    const val OptionCloud = "Облако и бэкап"
    const val OptionDelivery = "Доставка"
    const val OptionTransport = "Такси"
    const val OptionApps = "Приложения"
    const val OptionOther = "Прочее"
    const val AuditMultiHint = "Можно выбрать несколько"
    const val AuditNext = "Далее"

    const val ChargeCinema = "Кино+"
    const val ChargeCloud = "Облако"
    const val ChargeDelivery = "Доставка"
    const val ChargeTaxi = "Такси"
    const val ChargeApps = "Приложения"
}
