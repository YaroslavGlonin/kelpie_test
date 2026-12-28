package ru.moneyaudit.ab

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import ru.moneyaudit.data.AuditApiException
import ru.moneyaudit.domain.FailureReason
import ru.moneyaudit.testkit.FakeClock
import ru.moneyaudit.testkit.RecordingApi

class BucketingTest {

    @Test
    fun `same install id always lands in the same bucket`() {
        val bucket = Bucketing.bucketOf("install-42", EXPERIMENT_ID)
        repeat(5) { assertEquals(bucket, Bucketing.bucketOf("install-42", EXPERIMENT_ID)) }
    }

    @Test
    fun `same install id in another layer can land differently`() {
        assertNotEquals(
            Bucketing.bucketOf("install-42", EXPERIMENT_ID),
            Bucketing.bucketOf("install-42", "exp_other_layer"),
        )
    }

    @Test
    fun `bucketing is balanced enough for a 50-50 split`() {
        val candidate = (0 until 4_000).count { Bucketing.variantFor("install-$it", EXPERIMENT_ID) == Variant.Candidate }
        // 4000 установок: 50% ± 5% — этого хватает, чтобы бакетинг не был явным искажением.
        assertTrue(candidate in 1_800..2_200, "candidate share was ${candidate / 40.0}%")
    }

    @Test
    fun `bucket ids are unsigned so the split does not depend on hash sign`() {
        repeat(200) { index ->
            val bucket = Bucketing.bucketOf("install-$index", EXPERIMENT_ID)
            assertTrue(bucket in 0 until BUCKETS)
        }
    }
}

class ExperimentServiceTest {

    private val closed = object : KillSwitch {
        override fun isOpen(): Boolean = false
    }

    @Test
    fun `server assignment wins over local bucketing`() = runTest {
        val api = RecordingApi(variant = Variant.Candidate)
        val service = ExperimentService(api = api, killSwitch = closed)
        val assignment = service.assignment("install-1")

        assertEquals(Variant.Candidate, assignment.variant)
        assertEquals(AssignmentSource.Server, assignment.source)
        assertEquals(EXPERIMENT_LAYER, assignment.layer)
    }

    @Test
    fun `assignment is cached - a second call cannot flip the arm mid-session`() = runTest {
        val api = RecordingApi(variant = Variant.Candidate)
        val service = ExperimentService(api = api, killSwitch = closed)

        val first = service.assignment("install-1")
        api.variant = Variant.Control
        val second = service.assignment("install-1")

        assertEquals(Variant.Candidate, second.variant)
        assertEquals(AssignmentSource.Cached, second.source)
        assertEquals(1, api.sessionInstallIds.size)
        assertEquals(first.experimentId, second.experimentId)
    }

    @Test
    fun `server kill switch forces control even when the client is bucketed to candidate`() = runTest {
        val api = RecordingApi(variant = Variant.Candidate, quickAuditEnabled = false)
        val assignment = ExperimentService(api = api, killSwitch = closed).assignment("install-1")

        assertEquals(Variant.Control, assignment.variant)
        assertEquals(AssignmentSource.ServerDisabledByKillSwitch, assignment.source)
    }

    @Test
    fun `local kill switch forces control without a server change`() = runTest {
        val switch = DefaultKillSwitch()
        switch.setOpen(true)
        val assignment = ExperimentService(api = RecordingApi(variant = Variant.Candidate), killSwitch = switch).assignment("install-1")

        assertEquals(Variant.Control, assignment.variant)
        assertEquals(AssignmentSource.ServerDisabledByKillSwitch, assignment.source)
    }

    @Test
    fun `missing server assignment falls back to a deterministic local bucket`() = runTest {
        val api = object : RecordingApi() {
            override suspend fun startSession(installId: String) = ru.moneyaudit.data.SessionResponse(
                sessionId = "s",
                installId = installId,
                experiments = emptyList(),
            )
        }
        val first = ExperimentService(api = api, killSwitch = closed).assignment("install-7")
        val second = ExperimentService(api = api, killSwitch = closed).assignment("install-7")

        assertEquals(AssignmentSource.LocalBucket, first.source)
        assertEquals(first.variant, second.variant)
    }

    @Test
    fun `api error degrades to control, never to an unknown variant`() = runTest {
        val api = object : RecordingApi() {
            override suspend fun startSession(installId: String) = throw AuditApiException(FailureReason.Timeout, "timeout")
        }
        val assignment = ExperimentService(api = api, killSwitch = closed).assignment("install-1")

        assertEquals(Variant.Control, assignment.variant)
        assertEquals(AssignmentSource.ApiErrorFallback, assignment.source)
    }

    @Test
    fun `unknown wire variant is read as control`() {
        assertEquals(Variant.Control, Variant.fromWire("Z"))
        assertEquals(Variant.Control, Variant.fromWire(""))
    }

    @Test
    fun `assignment source wires match the event dictionary`() {
        assertEquals(
            listOf("server", "kill_switch", "local_bucket", "error_fallback", "cached"),
            AssignmentSource.entries.map { it.wire },
        )
    }
}
