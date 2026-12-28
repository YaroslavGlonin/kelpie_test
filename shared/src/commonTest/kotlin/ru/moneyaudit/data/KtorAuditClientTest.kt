package ru.moneyaudit.data

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import ru.moneyaudit.AppInfo
import ru.moneyaudit.ab.Variant
import ru.moneyaudit.data.mock.MockBackend
import ru.moneyaudit.data.mock.MockProfile
import ru.moneyaudit.domain.FailureReason
import ru.moneyaudit.testkit.blocking

private fun appInfo() = AppInfo(
    platform = "test",
    appVersion = "1.0.0",
    locale = "ru-RU",
    installId = "install-ktor",
    sessionId = "session-ktor",
)

private fun client(backend: MockBackend): Pair<KtorAuditClient, HttpClient> {
    val http = HttpClients.forEngine(backend.engine, appInfo())
    return KtorAuditClient(http) to http
}

/**
 * Эти тесты проверяют контракт: те же пути, те же DTO, те же заголовки,
 * что описаны в docs/02-api-changelog.md. Мок — не подмена интерфейса, а MockEngine.
 */
class KtorAuditClientTest {

    @Test
    fun `session request is anonymous by default and returns the server assignment`() = blocking {
        val backend = MockBackend(forceVariant = Variant.Candidate)
        val (api, http) = client(backend)

        val response = api.startSession("install-ktor")

        assertEquals("session-install-ktor", response.sessionId)
        assertEquals("B", response.experiments.single().variant)
        assertEquals(EXPERIMENT_ID_LOCAL, response.experiments.single().experimentId)
        assertTrue(response.flags.quickAuditEnabled)
        http.close()
    }

    @Test
    fun `quick audit sends the idempotency key and the api version header`() = blocking {
        val captured = mutableListOf<io.ktor.http.Headers>()
        val engine = MockEngine { request ->
            captured += request.headers
            respond(
                """{"auditId":"a1","recurring":[{"id":"c1","name":"Кино+","monthlyRub":599}],"monthlyTotalRub":1240,"yearlyTotalRub":14880}""",
                HttpStatusCode.OK,
                headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
        val recordingApi = KtorAuditClient(HttpClients.forEngine(engine, appInfo()))

        val response = recordingApi.quickAudit(
            request = QuickAuditRequest(installId = "install-ktor", answers = listOf(AnswerDto("q1", "o_media", "media"))),
            idempotencyKey = "audit-key-1",
        )

        assertEquals(1_240L, response.monthlyTotalRub)
        assertEquals(1, response.recurring.size)
        assertEquals("audit-key-1", captured.single()[ApiHeaders.IdempotencyKey])
        assertEquals(ApiContract.ApiVersion, captured.single()[ApiHeaders.ApiVersion])
        assertEquals("1.0.0", captured.single()[ApiHeaders.AppVersion])
        assertEquals("install-ktor", captured.single()[ApiHeaders.InstallId])
    }

    @Test
    fun `same idempotency key returns the same audit without a second calculation`() = blocking {
        val backend = MockBackend()
        val (api, http) = client(backend)
        val request = QuickAuditRequest(installId = "install-ktor", answers = listOf(AnswerDto("q1", "o_media", "media")))

        val first = api.quickAudit(request, "audit-key-1")
        val second = api.quickAudit(request, "audit-key-1")

        assertEquals(first.auditId, second.auditId)
        assertEquals(2, backend.auditCalls.size)
        assertEquals(1, backend.auditCalls.distinct().size)
        http.close()
    }

    @Test
    fun `404 on quick audit is a contract error the client maps to a server failure`() = blocking {
        val engine = MockEngine {
            respond("""{"error":"unknown_path"}""", HttpStatusCode.NotFound, headersOf(HttpHeaders.ContentType, "application/json"))
        }
        val api = KtorAuditClient(HttpClients.forEngine(engine, appInfo()))

        val error = assertFailsWith<AuditApiException> {
            api.quickAudit(QuickAuditRequest("install-ktor", emptyList()), "key")
        }
        assertEquals(FailureReason.ServerError, error.reason)
        assertEquals("http_404", error.message)
    }

    @Test
    fun `500 on quick audit maps to server_error and the flow can retry`() = blocking {
        val backend = MockBackend(profile = MockProfile.AuditServerError)
        val (api, http) = client(backend)

        val error = assertFailsWith<AuditApiException> {
            api.quickAudit(QuickAuditRequest("install-ktor", emptyList()), "key")
        }
        assertEquals(FailureReason.ServerError, error.reason)
        http.close()
    }

    @Test
    fun `unknown response fields do not break the client`() = blocking {
        val engine = MockEngine {
            respond(
                """{"auditId":"a1","monthlyTotalRub":1240,"yearlyTotalRub":14880,"recurring":[],"futureField":{"x":1}}""",
                HttpStatusCode.OK,
                headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
        val api = KtorAuditClient(HttpClients.forEngine(engine, appInfo()))
        val response = api.quickAudit(QuickAuditRequest("install-ktor", emptyList()), "key")

        assertEquals(1_240L, response.monthlyTotalRub)
        assertEquals("RUB", response.currency)
    }

    @Test
    fun `missing optional fields deserialize with defaults`() = blocking {
        val engine = MockEngine {
            respond("""{"sessionId":"s1","installId":"i1"}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
        }
        val api = KtorAuditClient(HttpClients.forEngine(engine, appInfo()))
        val response = api.startSession("i1")

        assertEquals(emptyList(), response.experiments)
        assertTrue(response.flags.quickAuditEnabled)
    }

    @Test
    fun `bank link returns a pending connection with a sync estimate`() = blocking {
        val backend = MockBackend()
        val (api, http) = client(backend)

        val response = api.startBankLink(BankLinkRequest(bankCode = "bank_1", entryPoint = "insight"))

        assertEquals("conn-bank_1", response.connectionId)
        assertEquals("pending", response.status)
        assertEquals(24, response.syncEtaHours)
        assertEquals(listOf("bank_1"), backend.bankLinkCalls)
        http.close()
    }

    @Test
    fun `questions endpoint serves the same configuration the mock screens use`() = blocking {
        val backend = MockBackend()
        val (api, http) = client(backend)

        val questions = api.onboardingQuestions("install-ktor").toDomain()

        assertEquals(3, questions.size)
        assertEquals(3, questions.first().options.size)
        assertEquals("q1_recurring", questions.first().id)
        assertTrue(questions.first().multiSelect)
        assertFalse(questions.last().multiSelect)
        assertEquals(listOf("install-ktor"), backend.questionsCalls)
        http.close()
    }

    @Test
    fun `the advertised result is reproducible from the real answers, not a fixture`() = blocking {
        val backend = MockBackend()
        val (api, http) = client(backend)

        // Те же три плитки q1, которые видит пользователь на экране.
        val request = QuickAuditRequest(
            installId = "install-ktor",
            answers = listOf(
                AnswerDto("q1_recurring", "o_media", "media"),
                AnswerDto("q1_recurring", "o_cloud", "cloud"),
                AnswerDto("q1_recurring", "o_delivery", "delivery"),
                AnswerDto("q2_extra", "o_other", "other"),
                AnswerDto("q3_usage", "u_half", "other"),
            ),
        )

        val response = api.quickAudit(request, "audit-key-demo")

        assertEquals(1_240L, response.monthlyTotalRub)
        assertEquals(14_880L, response.yearlyTotalRub)
        assertEquals(listOf("c_kino", "c_cloud", "c_delivery"), response.recurring.map { it.id })
        http.close()
    }
}

private const val EXPERIMENT_ID_LOCAL = "exp_2026_12_first_value_quick_audit"
