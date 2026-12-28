package ru.moneyaudit.data

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.ResponseException
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.serialization.json.Json
import ru.moneyaudit.AppInfo
import ru.moneyaudit.domain.FailureReason

/** Контракт ровно тот же, что заявлен в docs/02-api-changelog.md. */
interface AuditApi {
    suspend fun startSession(installId: String): SessionResponse
    suspend fun onboardingQuestions(installId: String): OnboardingQuestionsResponse
    suspend fun quickAudit(request: QuickAuditRequest, idempotencyKey: String): QuickAuditResponse
    suspend fun startBankLink(request: BankLinkRequest): BankLinkResponse
}

class AuditApiException(val reason: FailureReason, override val message: String) : Exception(message)

val ApiJson: Json = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    encodeDefaults = true
}

/**
 * Реальный HTTP-клиент: продакшн и мок отличаются только инжектом engine.
 * Один код, один сериализатор, одни заголовки версионирования и идемпотентности.
 * Сериализация явная (Json, не ContentNegotiation): контракт контролируется тестами на обеих целях.
 */
class KtorAuditClient(
    private val http: HttpClient,
    private val json: Json = ApiJson,
) : AuditApi {

    override suspend fun startSession(installId: String): SessionResponse = guard {
        json.decodeFromString<SessionResponse>(http.post(Paths.Session) { jsonBody(SessionRequest(installId = installId)) }.body())
    }

    override suspend fun onboardingQuestions(installId: String): OnboardingQuestionsResponse = guard {
        json.decodeFromString<OnboardingQuestionsResponse>(http.post(Paths.OnboardingQuestions) { jsonBody(InstallIdRequest(installId)) }.body())
    }

    override suspend fun quickAudit(request: QuickAuditRequest, idempotencyKey: String): QuickAuditResponse = guard {
        json.decodeFromString<QuickAuditResponse>(
            http.post(Paths.QuickAudit) {
                header(ApiHeaders.IdempotencyKey, idempotencyKey)
                jsonBody(request)
            }.body(),
        )
    }

    override suspend fun startBankLink(request: BankLinkRequest): BankLinkResponse = guard {
        json.decodeFromString<BankLinkResponse>(http.post(Paths.BankLink) { jsonBody(request) }.body())
    }

    private inline fun <reified T> HttpRequestBuilder.jsonBody(payload: T) {
        contentType(ContentType.Application.Json)
        header(ApiHeaders.ApiVersion, ApiContract.ApiVersion)
        setBody(json.encodeToString(payload))
    }

    private suspend inline fun <reified T> guard(block: suspend () -> T): T = try {
        block()
    } catch (error: AuditApiException) {
        throw error
    } catch (error: HttpRequestTimeoutException) {
        throw AuditApiException(FailureReason.Timeout, error.message ?: "timeout")
    } catch (error: ResponseException) {
        throw AuditApiException(FailureReason.ServerError, "http_${error.response.status.value}")
    } catch (error: Exception) {
        throw AuditApiException(FailureReason.ServerError, error.message ?: error.toString())
    }
}

@kotlinx.serialization.Serializable
data class InstallIdRequest(val installId: String)

object Paths {
    const val Session = "/v1/auth/session"
    const val OnboardingQuestions = "/v1/onboarding/questions"
    const val QuickAudit = "/v1/onboarding/quick-audit"
    const val BankLink = "/v1/connections/mock"
}

object ApiHeaders {
    const val IdempotencyKey = "Idempotency-Key"
    const val ApiVersion = "Api-Version"
    const val AppVersion = "X-App-Version"
    const val InstallId = "X-Install-Id"
}

object ApiContract {
    const val BaseUrl = "https://api.moneyaudit.test"
    const val ApiVersion = "2026-12-01"
    const val EventSchemaVersion = "1"
}

object HttpClients {
    fun forEngine(engine: HttpClientEngine, appInfo: AppInfo): HttpClient = HttpClient(engine) {
        install(HttpTimeout) {
            requestTimeoutMillis = 8_000
            connectTimeoutMillis = 4_000
            socketTimeoutMillis = 8_000
        }
        defaultRequest {
            url(ApiContract.BaseUrl)
            header(ApiHeaders.ApiVersion, ApiContract.ApiVersion)
            header(ApiHeaders.AppVersion, appInfo.appVersion)
            header(ApiHeaders.InstallId, appInfo.installId)
        }
        expectSuccess = true
    }
}
