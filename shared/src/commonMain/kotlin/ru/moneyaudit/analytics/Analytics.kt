package ru.moneyaudit.analytics

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import ru.moneyaudit.ab.Assignment
import ru.moneyaudit.core.AppClock
import ru.moneyaudit.data.ApiContract
import ru.moneyaudit.domain.AmountBand

/**
 * 12 событий эксперимента. События — код, а не таблица: их нельзя сломать молча.
 * Свойства всегда low-cardinality (бэнды сумм, а не сами суммы).
 */
sealed class AnalyticsEvent(val eventName: String) {
    abstract fun properties(): Map<String, Any?>

    data class InstallOpened(val foregroundMs: Long) : AnalyticsEvent("install_opened") {
        override fun properties(): Map<String, Any?> = mapOf("foreground_ms" to foregroundMs)
    }

    data class ExperimentAssigned(
        val experimentId: String,
        val variant: String,
        val source: String,
        val layer: String,
    ) : AnalyticsEvent("experiment_assigned") {
        override fun properties(): Map<String, Any?> = mapOf(
            "experiment_id" to experimentId,
            "variant" to variant,
            "assignment_source" to source,
            "layer" to layer,
        )
    }

    data class AuditStarted(
        val questionIndex: Int,
        val answeredCount: Int,
        val entryPath: String,
    ) : AnalyticsEvent("audit_started") {
        override fun properties(): Map<String, Any?> = mapOf(
            "question_index" to questionIndex,
            "answered_count" to answeredCount,
            "entry_path" to entryPath,
        )
    }

    data class AuditCompleted(
        val candidatesCount: Int,
        val monthlyTotalBand: AmountBand,
        val elapsedMs: Long,
    ) : AnalyticsEvent("audit_completed") {
        override fun properties(): Map<String, Any?> = mapOf(
            "candidates_count" to candidatesCount,
            "monthly_total_band" to monthlyTotalBand.wire,
            "elapsed_ms" to elapsedMs,
        )
    }

    data class AuditFailed(val reason: String, val elapsedMs: Long) : AnalyticsEvent("audit_failed") {
        override fun properties(): Map<String, Any?> = mapOf("reason" to reason, "elapsed_ms" to elapsedMs)
    }

    /** Факт показа экрана инсайта — в том числе пустого. Сам по себе полезностью не считается. */
    data class InsightViewed(
        val candidatesCount: Int,
        val monthlyTotalBand: AmountBand,
        val elapsedSinceInstallMs: Long,
    ) : AnalyticsEvent("insight_viewed") {
        override fun properties(): Map<String, Any?> = mapOf(
            "candidates_count" to candidatesCount,
            "monthly_total_band" to monthlyTotalBand.wire,
            "elapsed_since_install_ms" to elapsedSinceInstallMs,
        )
    }

    /** Primary метрика эксперимента: показан конкретный результат — сумма и хотя бы один кандидат. */
    data class UsefulInsightViewed(
        val candidatesCount: Int,
        val monthlyTotalBand: AmountBand,
        val elapsedSinceInstallMs: Long,
    ) : AnalyticsEvent("useful_insight_viewed") {
        override fun properties(): Map<String, Any?> = mapOf(
            "candidates_count" to candidatesCount,
            "monthly_total_band" to monthlyTotalBand.wire,
            "elapsed_since_install_ms" to elapsedSinceInstallMs,
        )
    }

    data class InsightCtaClicked(val cta: String, val entryPoint: String) : AnalyticsEvent("insight_cta_clicked") {
        override fun properties(): Map<String, Any?> = mapOf("cta" to cta, "entry_point" to entryPoint)
    }

    data class AccountConnectStarted(val entryPoint: String, val bankCode: String) : AnalyticsEvent("account_connect_started") {
        override fun properties(): Map<String, Any?> = mapOf("entry_point" to entryPoint, "bank_code" to bankCode)
    }

    /** Guardrail считается успешным подключением, а не намерением: линк подтверждён сервером. */
    data class AccountConnected(val entryPoint: String, val bankCode: String) : AnalyticsEvent("account_connected") {
        override fun properties(): Map<String, Any?> = mapOf("entry_point" to entryPoint, "bank_code" to bankCode)
    }

    data class AccountConnectFailed(val entryPoint: String, val bankCode: String, val reason: String) : AnalyticsEvent("account_connect_failed") {
        override fun properties(): Map<String, Any?> = mapOf("entry_point" to entryPoint, "bank_code" to bankCode, "reason" to reason)
    }

    data class RetentionD1(val daysSinceInstall: Int) : AnalyticsEvent("retention_d1") {
        override fun properties(): Map<String, Any?> = mapOf("days_since_install" to daysSinceInstall)
    }
}

data class CommonAttributes(
    val installId: String,
    val sessionId: String,
    val appVersion: String,
    val platform: String,
    val locale: String,
    val variant: String?,
)

/**Payload = common attributes + свойства события, ключи отсортированы для снапшот-тестов. */
class EventPayloadBuilder(
    private val clock: AppClock,
    private val commons: CommonAttributes,
) {
    fun build(event: AnalyticsEvent): JsonObject {
        val context = sortedMapOf<String, Any?>(
            "app_version" to commons.appVersion,
            "install_id" to commons.installId,
            "locale" to commons.locale,
            "platform" to commons.platform,
            "schema" to ApiContract.EventSchemaVersion,
            "session_id" to commons.sessionId,
            "variant" to commons.variant,
        )
        return buildJsonObject {
            put("event", event.eventName)
            put("ts", clock.nowMillis())
            put("ctx", jsonOf(context))
            put("props", jsonOf(event.properties().toSortedMap()))
        }
    }

    private fun jsonOf(source: Map<String, Any?>): JsonObject = buildJsonObject {
        for ((key, value) in source) {
            when (value) {
                null -> put(key, null as String?)
                is Number -> put(key, value)
                is Boolean -> put(key, value)
                else -> put(key, value.toString())
            }
        }
    }

    companion object {
        private fun sortedMapOf(vararg pairs: Pair<String, Any?>): Map<String, Any?> =
            pairs.toMap().toSortedMap()
    }
}

interface EventSink {
    fun write(payload: JsonObject)
}

class InMemoryEventSink : EventSink {
    private val records = mutableListOf<JsonObject>()
    val events: List<JsonObject> get() = records.toList()
    override fun write(payload: JsonObject) {
        records += payload
    }

    fun names(): List<String> = records.mapNotNull { payload -> (payload["event"] as? JsonPrimitive)?.content }

    fun propertiesOf(eventName: String): Map<String, String> {
        val payload = events.firstOrNull { (it["event"] as? JsonPrimitive)?.content == eventName }
            ?: return emptyMap()
        // ctx и props читаются вместе: install_id живёт в ctx, свойства события — в props.
        val merged = linkedMapOf<String, String>()
        for (key in listOf("ctx", "props")) {
            val obj = payload[key] as? JsonObject ?: continue
            for ((k, value) in obj) merged[k] = (value as? JsonPrimitive)?.content ?: value.toString()
        }
        return merged
    }
}

class RecordingEventSink : EventSink {
    val payloads: MutableList<String> = mutableListOf()
    override fun write(payload: JsonObject) {
        payloads += Json.encodeToString(JsonObject.serializer(), payload)
    }
}

/** Единственное место, которое добавляет common attributes и решает, куда отправить событие. */
interface EventTracker {
    fun log(event: AnalyticsEvent)
    fun attributeExperiment(assignment: Assignment)
    fun currentVariant(): String?
}

class BufferedEventTracker(
    clock: AppClock,
    commons: CommonAttributes,
    private val sinks: List<EventSink>,
) : EventTracker {
    private val clock: AppClock = clock
    private var commons: CommonAttributes = commons
    private val pending = mutableListOf<JsonObject>()

    override fun log(event: AnalyticsEvent) {
        val payload = EventPayloadBuilder(clock, commons).build(event)
        pending += payload
        sinks.forEach { it.write(payload) }
    }

    override fun attributeExperiment(assignment: Assignment) {
        commons = commons.copy(variant = assignment.variant.wire)
    }

    override fun currentVariant(): String? = commons.variant

    /** В проде здесь POST /v1/events/batch; в тестовом — буфер остаётся наблюдаемым. */
    fun bufferedCount(): Int = pending.size
}
