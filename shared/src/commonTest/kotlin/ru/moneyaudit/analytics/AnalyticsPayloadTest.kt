package ru.moneyaudit.analytics

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import ru.moneyaudit.ab.Assignment
import ru.moneyaudit.ab.AssignmentSource
import ru.moneyaudit.ab.EXPERIMENT_ID
import ru.moneyaudit.ab.EXPERIMENT_LAYER
import ru.moneyaudit.ab.Variant
import ru.moneyaudit.data.ApiContract
import ru.moneyaudit.domain.AmountBand
import ru.moneyaudit.testkit.FakeClock

private fun tracker(clock: FakeClock = FakeClock()) = Pair(
    BufferedEventTracker(
        clock = clock,
        commons = CommonAttributes(
            installId = "install-1",
            sessionId = "session-1",
            appVersion = "1.0.0",
            platform = "test",
            locale = "ru-RU",
            variant = null,
        ),
        sinks = listOf(),
    ),
    clock,
)

class AnalyticsPayloadTest {

    @Test
    fun `all twelve experiment events exist and are uniquely named`() {
        val names = listOf(
            AnalyticsEvent.InstallOpened(0L).eventName,
            AnalyticsEvent.ExperimentAssigned(EXPERIMENT_ID, "A", "server", EXPERIMENT_LAYER).eventName,
            AnalyticsEvent.AuditStarted(0, 1, "quick_audit").eventName,
            AnalyticsEvent.AuditCompleted(3, AmountBand.High, 1_000L).eventName,
            AnalyticsEvent.AuditFailed("offline", 1_000L).eventName,
            AnalyticsEvent.InsightViewed(3, AmountBand.High, 72_000L).eventName,
            AnalyticsEvent.UsefulInsightViewed(3, AmountBand.High, 72_000L).eventName,
            AnalyticsEvent.InsightCtaClicked("connect_bank", "insight").eventName,
            AnalyticsEvent.AccountConnectStarted("insight", "bank_1").eventName,
            AnalyticsEvent.AccountConnected("insight", "bank_1").eventName,
            AnalyticsEvent.AccountConnectFailed("insight", "bank_1", "offline").eventName,
            AnalyticsEvent.RetentionD1(1).eventName,
        )
        assertEquals(12, names.size)
        assertEquals(names.size, names.distinct().size)
        assertEquals(
            listOf(
                "install_opened",
                "experiment_assigned",
                "audit_started",
                "audit_completed",
                "audit_failed",
                "insight_viewed",
                "useful_insight_viewed",
                "insight_cta_clicked",
                "account_connect_started",
                "account_connected",
                "account_connect_failed",
                "retention_d1",
            ),
            names,
        )
    }

    @Test
    fun `primary metric and screen fact are distinct events with the same shape`() {
        val screen = EventPayloadBuilder(FakeClock(), CommonAttributes("i", "s", "1.0.0", "test", "ru-RU", "B"))
            .build(AnalyticsEvent.InsightViewed(0, AmountBand.Low, 72_000L))
        val useful = EventPayloadBuilder(FakeClock(), CommonAttributes("i", "s", "1.0.0", "test", "ru-RU", "B"))
            .build(AnalyticsEvent.UsefulInsightViewed(3, AmountBand.Medium, 72_000L))

        assertEquals("insight_viewed", screen["event"]!!.jsonPrimitive.content)
        assertEquals("useful_insight_viewed", useful["event"]!!.jsonPrimitive.content)
        assertEquals(
            screen["props"]!!.jsonObject.keys.toList(),
            useful["props"]!!.jsonObject.keys.toList(),
        )
        assertEquals("500_1500", useful["props"]!!.jsonObject["monthly_total_band"]!!.jsonPrimitive.content)
    }

    @Test
    fun `connect guardrail events separate intent from a confirmed connection`() {
        val commons = CommonAttributes("i", "s", "1.0.0", "test", "ru-RU", "A")
        val started = EventPayloadBuilder(FakeClock(), commons).build(AnalyticsEvent.AccountConnectStarted("connect_bank", "bank_1"))
        val connected = EventPayloadBuilder(FakeClock(), commons).build(AnalyticsEvent.AccountConnected("connect_bank", "bank_1"))
        val failed = EventPayloadBuilder(FakeClock(), commons).build(AnalyticsEvent.AccountConnectFailed("connect_bank", "bank_1", "timeout"))

        assertEquals("account_connect_started", started["event"]!!.jsonPrimitive.content)
        assertEquals("account_connected", connected["event"]!!.jsonPrimitive.content)
        assertEquals("timeout", failed["props"]!!.jsonObject["reason"]!!.jsonPrimitive.content)
        assertEquals("bank_1", connected["props"]!!.jsonObject["bank_code"]!!.jsonPrimitive.content)
    }

    @Test
    fun `payload carries common attributes and schema version`() {
        val (tracker, _) = tracker()
        val payload = EventPayloadBuilder(
            clock = FakeClock(startMillis = 111L),
            commons = CommonAttributes("install-1", "session-1", "1.0.0", "test", "ru-RU", "B"),
        ).build(AnalyticsEvent.InsightViewed(3, AmountBand.High, 72_000L))

        val ctx = payload["ctx"]!!.jsonObject
        assertEquals("install-1", ctx["install_id"]!!.jsonPrimitive.content)
        assertEquals("session-1", ctx["session_id"]!!.jsonPrimitive.content)
        assertEquals("B", ctx["variant"]!!.jsonPrimitive.content)
        assertEquals(ApiContract.EventSchemaVersion, ctx["schema"]!!.jsonPrimitive.content)
        assertEquals(111L, payload["ts"]!!.jsonPrimitive.content.toLong())
        assertEquals("insight_viewed", payload["event"]!!.jsonPrimitive.content)
    }

    @Test
    fun `sums are sent as bands, never as raw amounts`() {
        val payload = EventPayloadBuilder(
            clock = FakeClock(),
            commons = CommonAttributes("i", "s", "1.0.0", "test", "ru-RU", "B"),
        ).build(AnalyticsEvent.AuditCompleted(3, AmountBand.High, 1_000L))

        val props = payload["props"]!!.jsonObject
        assertEquals("1500_5000", props["monthly_total_band"]!!.jsonPrimitive.content)
        assertFalse(payload.toString().contains("1240"))
    }

    @Test
    fun `variant is attached to every event after assignment`() {
        val (tracker, _) = tracker()
        tracker.log(AnalyticsEvent.InstallOpened(0L))
        tracker.attributeExperiment(Assignment(EXPERIMENT_ID, Variant.Candidate, AssignmentSource.Server))
        tracker.log(AnalyticsEvent.InsightViewed(1, AmountBand.Medium, 1_000L))

        assertEquals("B", tracker.currentVariant())
        val payload = EventPayloadBuilder(FakeClock(), commonsOf(tracker)).build(AnalyticsEvent.RetentionD1(1))
        assertEquals("B", payload["ctx"]!!.jsonObject["variant"]!!.jsonPrimitive.content)
    }

    @Test
    fun `assignment source is reported so degraded arm assignment is visible in analytics`() {
        val payload = EventPayloadBuilder(FakeClock(), CommonAttributes("i", "s", "1.0.0", "test", "ru-RU", "A"))
            .build(AnalyticsEvent.ExperimentAssigned(EXPERIMENT_ID, "A", AssignmentSource.ApiErrorFallback.wire, EXPERIMENT_LAYER))

        val props = payload["props"]!!.jsonObject
        assertEquals("error_fallback", props["assignment_source"]!!.jsonPrimitive.content)
        assertEquals("onboarding", props["layer"]!!.jsonPrimitive.content)
    }

    @Test
    fun `event property keys are sorted for snapshot stability`() {
        val payload = EventPayloadBuilder(FakeClock(), CommonAttributes("i", "s", "1.0.0", "test", "ru-RU", "B"))
            .build(AnalyticsEvent.AuditStarted(2, 1, "quick_audit"))

        val keys = payload["props"]!!.jsonObject.keys.toList()
        assertEquals(keys.sorted(), keys)
    }

    @Test
    fun `amount bands match the event dictionary boundaries`() {
        assertEquals(AmountBand.Low, AmountBand.of(499L))
        assertEquals(AmountBand.Medium, AmountBand.of(500L))
        assertEquals(AmountBand.Medium, AmountBand.of(1_500L))
        assertEquals(AmountBand.High, AmountBand.of(1_501L))
        assertEquals(AmountBand.High, AmountBand.of(5_000L))
        assertEquals(AmountBand.VeryHigh, AmountBand.of(5_001L))
        assertTrue(AmountBand.entries.all { band -> AmountBand.of(0L) == AmountBand.Low || band.wire.isNotEmpty() })
    }

    private fun commonsOf(tracker: BufferedEventTracker) = CommonAttributes(
        installId = "install-1",
        sessionId = "session-1",
        appVersion = "1.0.0",
        platform = "test",
        locale = "ru-RU",
        variant = tracker.currentVariant(),
    )
}

class MoneyTest {

    @Test
    fun `amounts are grouped by thousands the way the design shows them`() {
        assertEquals("1 240 ₽", ru.moneyaudit.domain.Money.rub(1_240L))
        assertEquals("999 ₽", ru.moneyaudit.domain.Money.rub(999L))
        assertEquals("1 000 000 ₽", ru.moneyaudit.domain.Money.rub(1_000_000L))
        assertEquals("0 ₽", ru.moneyaudit.domain.Money.rub(0L))
    }
}
