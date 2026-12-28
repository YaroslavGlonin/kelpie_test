package ru.moneyaudit.ab

import ru.moneyaudit.core.Hash
import ru.moneyaudit.data.AuditApi
import ru.moneyaudit.data.ExperimentAssignmentDto

const val EXPERIMENT_ID = "exp_2026_12_first_value_quick_audit"
const val EXPERIMENT_LAYER = "onboarding"
const val BUCKETS = 1000

enum class Variant(val wire: String) {
    /** Текущий поток: регистрация -> подключение банка -> ночной синк -> инсайт. */
    Control("A"),

    /** Проверяемый поток: ценность (оценка расходов) до регистрации и банка. */
    Candidate("B"),
    ;

    companion object {
        fun fromWire(value: String): Variant = entries.firstOrNull { it.wire == value } ?: Control
    }
}

enum class AssignmentSource(val wire: String) {
    Server("server"),
    ServerDisabledByKillSwitch("kill_switch"),
    LocalBucket("local_bucket"),
    ApiErrorFallback("error_fallback"),
    Cached("cached"),
}

data class Assignment(
    val experimentId: String,
    val variant: Variant,
    val source: AssignmentSource,
    val layer: String = EXPERIMENT_LAYER,
)

/**
 * Локальный бакетинг — только фолбэк, когда сервер не прислал назначение.
 * Тот же install_id всегда даёт ту же руку: случайность на клиентах ломает A/B.
 */
object Bucketing {
    fun bucketOf(installId: String, experimentId: String, buckets: Int = BUCKETS): Int =
        (Hash.unsigned("$experimentId|$installId") % buckets.toLong()).toInt()

    fun variantFor(installId: String, experimentId: String, buckets: Int = BUCKETS): Variant =
        if (bucketOf(installId, experimentId, buckets) < buckets / 2) Variant.Control else Variant.Candidate
}

/**
 * Сервер — источник истины по руке. Клиент: кэширует назначение, деградирует в Control.
 * Kill switch сбрасывает весь трафик в Control без релиза.
 */
class ExperimentService(
    private val api: AuditApi,
    private val killSwitch: KillSwitch = DefaultKillSwitch(),
) {
    private var cached: Assignment? = null

    suspend fun assignment(installId: String): Assignment {
        cached?.let { return it.copy(source = AssignmentSource.Cached) }

        val assignment = try {
            val session = api.startSession(installId)
            when {
                !session.flags.quickAuditEnabled || killSwitch.isOpen() ->
                    Assignment(EXPERIMENT_ID, Variant.Control, AssignmentSource.ServerDisabledByKillSwitch)

                else -> session.experimentOrNull()?.let { dto ->
                    Assignment(
                        experimentId = dto.experimentId,
                        variant = Variant.fromWire(dto.variant),
                        source = AssignmentSource.Server,
                        layer = dto.layer,
                    )
                } ?: Assignment(EXPERIMENT_ID, Bucketing.variantFor(installId, EXPERIMENT_ID), AssignmentSource.LocalBucket)
            }
        } catch (error: Exception) {
            // Fail-safe: неизвестный вариант никогда не должен показывать новый поток.
            Assignment(EXPERIMENT_ID, Variant.Control, AssignmentSource.ApiErrorFallback)
        }

        cached = assignment
        return assignment
    }

    fun cachedAssignmentOrNull(): Assignment? = cached

    private fun ru.moneyaudit.data.SessionResponse.experimentOrNull(): ExperimentAssignmentDto? =
        experiments.firstOrNull { it.experimentId == EXPERIMENT_ID }
}

interface KillSwitch {
    fun isOpen(): Boolean
}

class DefaultKillSwitch(private var open: Boolean = false) : KillSwitch {
    fun setOpen(value: Boolean) {
        open = value
    }

    override fun isOpen(): Boolean = open
}
