package ru.moneyaudit.data.mock

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.serialization.json.Json
import ru.moneyaudit.ab.EXPERIMENT_ID
import ru.moneyaudit.ab.EXPERIMENT_LAYER
import ru.moneyaudit.ab.Bucketing
import ru.moneyaudit.ab.Variant
import ru.moneyaudit.data.ApiHeaders
import ru.moneyaudit.data.ApiJson
import ru.moneyaudit.data.AuditApiException
import ru.moneyaudit.data.BankLinkRequest
import ru.moneyaudit.data.BankLinkResponse
import ru.moneyaudit.data.DefaultQuestions
import ru.moneyaudit.data.ExperimentAssignmentDto
import ru.moneyaudit.data.FlagsDto
import ru.moneyaudit.data.InstallIdRequest
import ru.moneyaudit.data.OnboardingQuestionsResponse
import ru.moneyaudit.data.OptionDto
import ru.moneyaudit.data.Paths
import ru.moneyaudit.data.QuestionDto
import ru.moneyaudit.data.QuickAuditRequest
import ru.moneyaudit.data.QuickAuditResponse
import ru.moneyaudit.data.SessionRequest
import ru.moneyaudit.data.SessionResponse
import ru.moneyaudit.domain.FailureReason

/**
 * Мок вместо сервера: MockEngine, те же пути, те же DTO, тот же сериализатор.
 * Профили позволяют показать Loading / Error / Offline / Empty на реальных экранах.
 */
enum class MockProfile { Success, AuditServerError, AuditEmpty, Offline, Timeout }

class MockBackend(
    private val profile: MockProfile = MockProfile.Success,
    private val json: Json = ApiJson,
    private val forceVariant: Variant? = null,
) {
    val auditCalls: MutableList<String> = mutableListOf()
    val sessionCalls: MutableList<String> = mutableListOf()
    val bankLinkCalls: MutableList<String> = mutableListOf()
    val questionsCalls: MutableList<String> = mutableListOf()

    private val auditCache = mutableMapOf<String, QuickAuditResponse>()

    val engine: MockEngine = MockEngine { request ->
        when (request.url.encodedPath) {
            Paths.Session -> {
                val installId = json.decodeFromString<SessionRequest>(request.body.text()).installId
                sessionCalls += installId
                ok(sessionResponse(installId))
            }

            Paths.OnboardingQuestions -> {
                val installId = json.decodeFromString<InstallIdRequest>(request.body.text()).installId
                questionsCalls += installId
                ok(questionsResponse())
            }

            Paths.QuickAudit -> {
                val body = json.decodeFromString<QuickAuditRequest>(request.body.text())
                val key = request.headers[ApiHeaders.IdempotencyKey]
                    ?: error("${ApiHeaders.IdempotencyKey} обязателен для quick-audit")
                auditCalls += key
                when (profile) {
                    MockProfile.AuditServerError -> errorResponse(HttpStatusCode.InternalServerError, "audit_unavailable")
                    MockProfile.Offline -> throw AuditApiException(FailureReason.Offline, "offline")
                    MockProfile.Timeout -> throw AuditApiException(FailureReason.Timeout, "timeout")
                    else -> ok(auditFor(body, key))
                }
            }

            Paths.BankLink -> {
                val body = json.decodeFromString<BankLinkRequest>(request.body.text())
                bankLinkCalls += body.bankCode
                ok(BankLinkResponse(connectionId = "conn-${body.bankCode}", status = "pending", syncEtaHours = 24))
            }

            else -> errorResponse(HttpStatusCode.NotFound, "unknown_path")
        }
    }

    /** Sticky-назначение на сервере: один install_id -> одна рука, независимо от числа сессий. */
    private fun sessionResponse(installId: String): SessionResponse {
        val variant = forceVariant ?: Bucketing.variantFor(installId, EXPERIMENT_ID)
        return SessionResponse(
            sessionId = "session-$installId",
            installId = installId,
            experiments = listOf(
                ExperimentAssignmentDto(
                    experimentId = EXPERIMENT_ID,
                    variant = variant.wire,
                    layer = EXPERIMENT_LAYER,
                ),
            ),
            flags = FlagsDto(quickAuditEnabled = profile != MockProfile.AuditServerError),
        )
    }

    private fun questionsResponse(): OnboardingQuestionsResponse = OnboardingQuestionsResponse(
        questions = DefaultQuestions.all.map { question ->
            QuestionDto(
                id = question.id,
                title = question.title,
                multiSelect = question.multiSelect,
                options = question.options.map { option ->
                    OptionDto(id = option.id, label = option.label, category = option.category.wire)
                },
            )
        },
    )

    /**
     * Правило рекуррентности на моке — общее с testkit (RecurringCatalog):
     * ответ отметил категорию -> кандидат этой категории, сумма = сумма кандидатов.
     */
    private fun auditFor(request: QuickAuditRequest, idempotencyKey: String): QuickAuditResponse {
        auditCache[idempotencyKey]?.let { return it }

        val calculated = RecurringCatalog.auditFor(request.answers, auditId = "audit-$idempotencyKey")
        val response = if (profile == MockProfile.AuditEmpty) {
            QuickAuditResponse(auditId = calculated.auditId)
        } else {
            calculated
        }
        auditCache[idempotencyKey] = response
        return response
    }

    private inline fun <reified T> MockRequestHandleScope.ok(body: T) = respond(
        content = json.encodeToString(body),
        status = HttpStatusCode.OK,
        headers = jsonHeaders(),
    )

    private fun MockRequestHandleScope.errorResponse(code: HttpStatusCode, message: String) = respond(
        content = """{"error":"$message"}""",
        status = code,
        headers = jsonHeaders(),
    )

    private fun jsonHeaders() = headersOf(HttpHeaders.ContentType, io.ktor.http.ContentType.Application.Json.toString())
}

private fun OutgoingContent.text(): String = (this as? TextContent)?.text.orEmpty()
