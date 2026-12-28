package ru.moneyaudit.domain

/**
 * Денежное представление в минимальных единицах (рублях целиком).
 * В аналитику суммы никогда не уходят сырыми — только корзинками (AmountBand).
 */
object Money {
    fun groupRub(value: Long): String {
        val negative = value < 0
        val digits = if (negative) value.toString().drop(1) else value.toString()
        val builder = StringBuilder()
        for ((index, char) in digits.reversed().withIndex()) {
            if (index > 0 && index % 3 == 0) builder.append(' ')
            builder.append(char)
        }
        val grouped = builder.reverse().toString()
        return if (negative) "-$grouped" else grouped
    }

    fun rub(value: Long): String = "${groupRub(value)} ₽"
}

/** Низкая кардинальность = дешёвая аналитика и никаких PII по суммам. */
enum class AmountBand(val wire: String) {
    Low("lt_500"),
    Medium("500_1500"),
    High("1500_5000"),
    VeryHigh("gt_5000"),
    ;

    companion object {
        fun of(monthlyRub: Long): AmountBand = when {
            monthlyRub < 500 -> Low
            monthlyRub <= 1_500 -> Medium
            monthlyRub <= 5_000 -> High
            else -> VeryHigh
        }
    }
}

enum class Confidence(val wire: String) {
    High("high"),
    Medium("medium"),
    Low("low"),
    ;

    companion object {
        fun fromWire(value: String): Confidence = entries.firstOrNull { it.wire == value } ?: Low
    }
}

enum class SpendCategory(val wire: String) {
    Media("media"),
    Cloud("cloud"),
    Delivery("delivery"),
    Transport("transport"),
    SubscriptionsApps("apps"),
    Other("other"),
    ;

    companion object {
        fun fromWire(value: String): SpendCategory = entries.firstOrNull { it.wire == value } ?: Other
    }
}

/** Кандидат в «ненужные подписки»: результат серверных правил рекуррентности. */
data class RecurringCharge(
    val id: String,
    val name: String,
    val providerHint: String,
    val monthlyRub: Long,
    val confidence: Confidence,
    val category: SpendCategory,
) {
    val yearlyRub: Long get() = monthlyRub * 12
}

data class AuditResult(
    val auditId: String,
    val charges: List<RecurringCharge>,
    val monthlyTotalRub: Long,
    val yearlyTotalRub: Long,
    val currency: String,
) {
    val isEmpty: Boolean get() = charges.isEmpty()

    /** Доля подписки в общем расходе — для прогресс-полоски на плитке. */
    fun shareOf(charge: RecurringCharge): Float {
        if (monthlyTotalRub <= 0L) return 0f
        return (charge.monthlyRub.toFloat() / monthlyTotalRub.toFloat()).coerceIn(0f, 1f)
    }
}

data class AuditQuestion(
    val id: String,
    val title: String,
    val options: List<QuestionOption>,
    /** Мультивыбор: «за что вы платите каждый месяц» — можно отметить несколько категорий. */
    val multiSelect: Boolean = true,
)

data class QuestionOption(
    val id: String,
    val label: String,
    val category: SpendCategory,
)

/** Ответ пользователя: категория — сырьё для серверных правил рекуррентности. */
data class AuditAnswer(
    val questionId: String,
    val optionId: String,
    val category: SpendCategory,
)

enum class FailureReason(val wire: String) {
    Offline("offline"),
    ServerError("server_error"),
    Timeout("timeout"),
    ;

    companion object {
        fun fromWire(value: String): FailureReason = entries.firstOrNull { it.wire == value } ?: ServerError
    }
}
