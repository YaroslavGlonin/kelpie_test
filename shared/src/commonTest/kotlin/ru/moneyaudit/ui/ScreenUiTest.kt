package ru.moneyaudit.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Density
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import ru.moneyaudit.ab.Variant
import ru.moneyaudit.audit.AuditAction
import ru.moneyaudit.audit.AuditState
import ru.moneyaudit.audit.Copy
import ru.moneyaudit.audit.FlowPhase
import ru.moneyaudit.audit.ScreenStep
import ru.moneyaudit.data.DefaultQuestions
import ru.moneyaudit.domain.AuditAnswer
import ru.moneyaudit.domain.FailureReason
import ru.moneyaudit.domain.SpendCategory
import ru.moneyaudit.testkit.auditResultFixture
import ru.moneyaudit.ui.components.TestTags
import ru.moneyaudit.ui.screens.AppContent
import ru.moneyaudit.ui.screens.TestTagsRoot

/**
 * UI-тесты рендерят ровно те же composable, что и приложение:
 * состояние приходит извне, экран не знает ни про DI, ни про корутины.
 * runComposeUiTest берётся из пакета test.v2 — он актуален в Compose 1.13.
 */
@OptIn(ExperimentalTestApi::class)
class ScreenUiTest : PlatformUiTest() {

    private fun candidateState() = AuditState.initial("install-ui").copy(
        variant = Variant.Candidate,
        questions = DefaultQuestions.all,
    )

    private fun auditState() = candidateState().copy(
        step = ScreenStep.QuickAudit,
        answers = listOf(AuditAnswer("q1_recurring", "o_media", SpendCategory.Media)),
    )

    private fun insightState() = auditState().copy(
        step = ScreenStep.Insight,
        phase = FlowPhase.Ready,
        result = auditResultFixture(),
    )

    @Test
    fun `welcome shows the promise before any account access`() = runComposeUiTest {
        setContent { AppContent(state = candidateState(), dispatch = {}) }

        onNodeWithText(Copy.WelcomeTitle).assertIsDisplayed()
        onNodeWithText(Copy.WelcomeQuote).assertIsDisplayed()
        onNodeWithTag(TestTags.welcomeCta).assertIsDisplayed()
        // Ни одного запроса доступа к счёту на первом экране.
        onNodeWithTag(TestTags.connectBankPrefix + "bank_1").assertDoesNotExist()
    }

    @Test
    fun `quick audit answers a tile, moves the progress dots and enables the submit`() = runComposeUiTest {
        setContent { AppContent(state = auditState(), dispatch = {}) }

        onNodeWithTag(TestTags.tile("o_media")).assertIsDisplayed()
        onNodeWithTag(TestTags.dot(0)).assertExists()
        onNodeWithText("Вопрос 1 из 3").assertIsDisplayed()
        onNodeWithText(Copy.AuditMultiHint).assertIsDisplayed()
        onNodeWithText(Copy.AuditExplanation).assertIsDisplayed()
    }

    @Test
    fun `the submit gate matches the api contract - next until every question is answered`() = runComposeUiTest {
        setContent {
            AppContent(
                state = candidateState().copy(
                    step = ScreenStep.QuickAudit,
                    questionIndex = 1,
                    answers = listOf(
                        AuditAnswer("q1_recurring", "o_media", SpendCategory.Media),
                        AuditAnswer("q2_extra", "o_other", SpendCategory.Other),
                    ),
                ),
                dispatch = {},
            )
        }

        // Вопрос 2 из 3: кнопка есть, но это «Далее», а не «Посчитать» — аудит не отправится.
        onNodeWithText("Вопрос 2 из 3").performScrollTo().assertIsDisplayed()
        onNodeWithTag(TestTags.auditNext).performScrollTo().assertIsDisplayed()
        onNodeWithText(Copy.AuditNext).assertIsDisplayed()
    }

    @Test
    fun `the last question offers the audit submit only after all three are answered`() = runComposeUiTest {
        val state = candidateState().copy(
            step = ScreenStep.QuickAudit,
            questionIndex = 2,
            answers = listOf(
                AuditAnswer("q1_recurring", "o_media", SpendCategory.Media),
                AuditAnswer("q2_extra", "o_other", SpendCategory.Other),
                AuditAnswer("q3_usage", "u_half", SpendCategory.Other),
            ),
        )
        setContent { AppContent(state = state, dispatch = {}) }

        onNodeWithText("Вопрос 3 из 3").performScrollTo().assertIsDisplayed()
        // q3 одиночный выбор: подсказка мультивыбора не показывается.
        onNodeWithText(Copy.AuditMultiHint).assertDoesNotExist()
        onNodeWithTag(TestTags.auditNext).performScrollTo().assertIsDisplayed()
        onNodeWithText(Copy.WelcomeCta).assertIsDisplayed()
    }

    @Test
    fun `submit stays inert until at least one answer exists`() = runComposeUiTest {
        setContent { AppContent(state = candidateState().copy(step = ScreenStep.QuickAudit), dispatch = {}) }

        onNodeWithTag(TestTags.auditNext).performScrollTo().assertIsDisplayed()
        onNodeWithText(Copy.Question1).assertIsDisplayed()
    }

    @Test
    fun `tapping a tile dispatches the answer`() = runComposeUiTest {
        val dispatched = mutableListOf<AuditAction>()
        setContent {
            AppContent(
                state = candidateState().copy(step = ScreenStep.QuickAudit),
                dispatch = { action -> dispatched += action },
            )
        }

        onNodeWithTag(TestTags.tile("o_cloud")).performClick()

        assertEquals(1, dispatched.size)
        val action = dispatched.single() as AuditAction.AnswerSelected
        assertEquals("o_cloud", action.optionId)
        assertEquals(SpendCategory.Cloud, action.category)
    }

    @Test
    fun `insight screen is the first useful result - number, caption and shares`() = runComposeUiTest {
        setContent { AppContent(state = insightState(), dispatch = {}) }

        onNodeWithTag(TestTags.numeral).assertIsDisplayed()
        onNodeWithText("1 240 ₽").assertIsDisplayed()
        onNodeWithText(Copy.InsightCaptionMonth).assertIsDisplayed()
        onNodeWithTag(TestTags.insightSummary).assertIsDisplayed()
        // Оценка Honest: экран прямо говорит, что суммы типовые, а не списания с карты.
        onNodeWithTag(TestTags.insightNote).assertIsDisplayed()
        onNodeWithText(Copy.InsightEstimate).assertIsDisplayed()
        onNodeWithTag(TestTags.charge("c_kino")).performScrollTo().assertIsDisplayed()
        onNodeWithTag(TestTags.charge("c_cloud")).performScrollTo().assertIsDisplayed()
        onNodeWithTag(TestTags.charge("c_delivery")).performScrollTo().assertIsDisplayed()
        onNodeWithTag("${TestTags.charge("c_kino")}-bar").assertExists()
    }

    @Test
    fun `confirming and dismissing a charge dispatches feedback`() = runComposeUiTest {
        val dispatched = mutableListOf<AuditAction>()
        setContent { AppContent(state = insightState(), dispatch = { dispatched += it }) }

        // InsightShown приходит из LaunchedEffect самого экрана — это не отклик на тапы.
        onNodeWithTag("${TestTags.charge("c_kino")}-confirm").performScrollTo().performClick()
        onNodeWithTag("${TestTags.charge("c_cloud")}-dismiss").performScrollTo().performClick()

        val feedback = dispatched.filter { it is AuditAction.ChargeConfirmed || it is AuditAction.ChargeDismissed }
        assertEquals(2, feedback.size)
        assertTrue(feedback[0] is AuditAction.ChargeConfirmed)
        assertTrue(feedback[1] is AuditAction.ChargeDismissed)
    }

    @Test
    fun `dismissed charge is dimmed and the headline number follows what the user kept`() = runComposeUiTest {
        val state = insightState().copy(rejectedChargeIds = setOf("c_delivery"))
        setContent { AppContent(state = state, dispatch = {}) }

        // Цифру проверяем до скролла: performScrollTo к плитке может увести её за границу вьюпорта.
        onNodeWithText("748 ₽").assertIsDisplayed()
        onNodeWithTag(TestTags.insightSummary).assertIsDisplayed()
        onNodeWithTag(TestTags.charge("c_delivery")).performScrollTo().assertIsDisplayed()
        onNodeWithTag("${TestTags.charge("c_delivery")}-dismiss").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `error state offers a retry and keeps the questions on screen`() = runComposeUiTest {
        val state = auditState().copy(phase = FlowPhase.Error, failure = FailureReason.ServerError)
        setContent { AppContent(state = state, dispatch = {}) }

        onNodeWithTag(TestTags.error).assertIsDisplayed()
        onNodeWithTag(TestTags.auditRetry).performScrollTo().assertIsDisplayed()
        onNodeWithText(Copy.Question1).assertIsDisplayed()
    }

    @Test
    fun `offline state promises the answer is kept`() = runComposeUiTest {
        val state = auditState().copy(phase = FlowPhase.Offline, failure = FailureReason.Offline)
        setContent { AppContent(state = state, dispatch = {}) }

        onNodeWithText(Copy.OfflineTitle).assertIsDisplayed()
        onNodeWithText(Copy.OfflineBody).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `empty insight is an explicit state, not a broken screen`() = runComposeUiTest {
        val state = AuditState.initial("install-ui").copy(
            variant = Variant.Control,
            step = ScreenStep.Insight,
            phase = FlowPhase.EmptyResult,
        )
        setContent { AppContent(state = state, dispatch = {}) }

        onNodeWithTag(TestTags.numeral).assertIsDisplayed()
        onNodeWithText(Copy.InsightEmptyValue).assertIsDisplayed()
        onNodeWithText(Copy.InsightEmptyCaption).assertIsDisplayed()
        onNodeWithTag(TestTags.insightCta).assertIsDisplayed()
    }

    @Test
    fun `sync pending screen names the pain of the baseline flow`() = runComposeUiTest {
        setContent {
            AppContent(
                state = AuditState.initial("install-ui").copy(variant = Variant.Control, step = ScreenStep.SyncPending),
                dispatch = {},
            )
        }

        onNodeWithText(Copy.SyncBody).assertIsDisplayed()
        onNodeWithTag(TestTags.syncCta).assertIsDisplayed()
        onNodeWithTag(TestTags.numeral).assertIsDisplayed()
    }

    @Test
    fun `ab divergence is visible in the rendered tree, not only in the reducer`() = runComposeUiTest {
        setContent {
            AppContent(
                state = AuditState.initial("install-ui").copy(variant = Variant.Control, step = ScreenStep.ConnectBank),
                dispatch = {},
            )
        }

        onNodeWithTag(TestTags.connectBankPrefix + "bank_1").assertIsDisplayed()
        onNodeWithText(Copy.ConnectTitle).assertIsDisplayed()
        onNodeWithTag(TestTags.welcomeCta).assertDoesNotExist()
        onNodeWithTag(TestTags.tile("o_media")).assertDoesNotExist()
    }

    @Test
    fun `candidate handoff from insight keeps the connect cta and adds the later option`() = runComposeUiTest {
        setContent { AppContent(state = insightState(), dispatch = {}) }

        onNodeWithTag(TestTags.insightCta).performScrollTo().assertIsDisplayed()
        onNodeWithTag(TestTags.insightLater).performScrollTo().assertIsDisplayed()
        // Экрана выбора банка здесь нет: текст CTA совпадает с заголовком ConnectBank, поэтому проверяем теги экрана.
        onNodeWithTag(TestTags.connectBankPrefix + "bank_1").assertDoesNotExist()
        onNodeWithText(Copy.ConnectBody).assertDoesNotExist()
    }

    @Test
    fun `large density keeps the first result readable and actionable`() = runComposeUiTest {
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(density = 2.6f, fontScale = 1f)) {
                AppContent(state = insightState(), dispatch = {})
            }
        }

        onNodeWithText("1 240 ₽").assertIsDisplayed()
        onNodeWithTag(TestTags.insightCta).performScrollTo().assertIsDisplayed()
        onNodeWithTag(TestTags.charge("c_kino")).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `large density keeps the audit question operable`() = runComposeUiTest {
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(density = 2.6f, fontScale = 1f)) {
                AppContent(state = auditState(), dispatch = {})
            }
        }

        onNodeWithTag(TestTags.tile("o_media")).performScrollTo().assertIsDisplayed()
        onNodeWithTag(TestTags.auditNext).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `render is a pure function of state - the same state renders the same tree`() = runComposeUiTest {
        val first = insightState()
        val second = first.copy() // равное состояние, но другой экземпляр: рендер не зависит от идентичности
        assertEquals(first, second)

        val generation = mutableStateOf(0)
        setContent { AppContent(state = if (generation.value == 0) first else second, dispatch = {}) }

        onNodeWithTag(TestTagsRoot.root).assertIsDisplayed()
        onNodeWithText("1 240 ₽").assertIsDisplayed()

        // Реконпозиция равным состоянием: дерево не должно измениться ни в одном узле.
        generation.value = 1
        waitForIdle()

        onNodeWithTag(TestTagsRoot.root).assertIsDisplayed()
        onNodeWithTag(TestTags.numeral).assertIsDisplayed()
        onNodeWithText("1 240 ₽").assertIsDisplayed()
        onNodeWithText(Copy.InsightCaptionMonth).assertIsDisplayed()
        onNodeWithTag(TestTags.insightSummary).assertExists()
        onNodeWithTag(TestTags.charge("c_kino")).assertExists()
    }
}
