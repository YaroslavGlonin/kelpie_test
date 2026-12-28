package ru.moneyaudit.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import ru.moneyaudit.ab.Variant
import ru.moneyaudit.audit.AuditAction
import ru.moneyaudit.audit.AuditState
import ru.moneyaudit.audit.Copy
import ru.moneyaudit.audit.FlowPhase
import ru.moneyaudit.domain.Money
import ru.moneyaudit.domain.SpendCategory
import ru.moneyaudit.ui.components.AccentQuoteCard
import ru.moneyaudit.ui.components.AppIcons
import ru.moneyaudit.ui.components.ClusterPanel
import ru.moneyaudit.ui.components.HeaderRow
import ru.moneyaudit.ui.components.IconTile
import ru.moneyaudit.ui.components.NumeralCard
import ru.moneyaudit.ui.components.PrimaryButton
import ru.moneyaudit.ui.components.ProgressDots
import ru.moneyaudit.ui.components.SecondaryButton
import ru.moneyaudit.ui.components.SmallButton
import ru.moneyaudit.ui.components.SpendTile
import ru.moneyaudit.ui.components.TestTags
import ru.moneyaudit.ui.theme.AppSpacing

typealias Dispatch = (AuditAction) -> Unit

private fun iconFor(category: SpendCategory) = when (category) {
    SpendCategory.Media -> AppIcons.Media
    SpendCategory.Cloud -> AppIcons.Cloud
    SpendCategory.Delivery -> AppIcons.Delivery
    SpendCategory.Transport -> AppIcons.Transport
    SpendCategory.SubscriptionsApps -> AppIcons.Apps
    SpendCategory.Other -> AppIcons.Other
}

@Composable
fun WelcomeScreen(state: AuditState, dispatch: Dispatch) {
    Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.l)) {
        Text(Copy.WelcomeTitle, style = MaterialTheme.typography.headlineSmall)
        Text(Copy.WelcomeSubtitle, style = MaterialTheme.typography.bodySmall)
        AccentQuoteCard(Copy.WelcomeQuote)
        ClusterPanel(caption = "Начать") {
            Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.s)) {
                PrimaryButton(
                    label = Copy.WelcomeCta,
                    onClick = { dispatch(AuditAction.FlowStarted) },
                    testTag = TestTags.welcomeCta,
                )
                SecondaryButton(
                    label = Copy.WelcomeSecondary,
                    onClick = { dispatch(AuditAction.ConnectBankRequested) },
                    testTag = TestTags.welcomeSecondary,
                )
            }
        }
    }
}

@Composable
fun QuickAuditScreen(state: AuditState, dispatch: Dispatch) {
    val question = state.currentQuestion()
    val isLastQuestion = state.questionIndex >= state.questions.lastIndex

    Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.l)) {
        ProgressDots(total = state.questions.size.coerceAtLeast(1), done = state.answeredQuestionCount())

        ClusterPanel(
            caption = "Вопрос ${state.questionIndex + 1} из ${state.questions.size.coerceAtLeast(1)}",
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.s)) {
                if (question != null) {
                    Text(text = question.title, style = MaterialTheme.typography.titleMedium)
                    if (question.multiSelect) {
                        Text(Copy.AuditMultiHint, style = MaterialTheme.typography.bodySmall)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.s)) {
                    question?.options?.forEach { option ->
                        val answered = state.answers.any { it.optionId == option.id }
                        IconTile(
                            icon = iconFor(option.category),
                            label = option.label,
                            selected = answered,
                            marked = answered,
                            testTag = TestTags.tile(option.id),
                            onClick = { dispatch(AuditAction.AnswerSelected(question.id, option.id, option.category)) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }

        AccentQuoteCard(Copy.AuditExplanation)

        when (state.phase) {
            FlowPhase.Loading -> Text(
                text = "Считаем…",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.testTag(TestTags.loading),
            )

            FlowPhase.Error, FlowPhase.Offline -> Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.s)) {
                Text(
                    text = if (state.phase == FlowPhase.Offline) Copy.OfflineTitle else Copy.ErrorTitle,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.testTag(TestTags.error),
                )
                Text(Copy.OfflineBody, style = MaterialTheme.typography.bodySmall)
                PrimaryButton(
                    label = Copy.ErrorRetry,
                    onClick = { dispatch(AuditAction.AuditRetry) },
                    testTag = TestTags.auditRetry,
                )
            }

            else -> PrimaryButton(
                // Send gate ровно тот же, что контракт API: без ответа на текущий вопрос
                // дальше не идём, аудит отправляется только после всех трёх вопросов.
                label = if (isLastQuestion) Copy.WelcomeCta else Copy.AuditNext,
                enabled = state.currentQuestionAnswered(),
                onClick = {
                    if (isLastQuestion) dispatch(AuditAction.AuditSubmitted)
                    else dispatch(AuditAction.QuestionAdvanced)
                },
                testTag = TestTags.auditNext,
            )
        }
    }
}

@Composable
fun InsightCardScreen(state: AuditState, dispatch: Dispatch) {
    LaunchedEffect(Unit) { dispatch(AuditAction.InsightShown) }

    val result = state.result
    val serverEmpty = result == null || result.isEmpty
    // Крупная цифра — то, что пользователь подтвердил: кандидаты без «Не моё».
    // События аналитики при этом считают серверную сумму (docs/03): цифра и метрика
    // отвечают разным вопросам, обе стороны зафиксированы в QA-заметках.
    val charges = state.visibleCharges()
    val isEmpty = serverEmpty || charges.isEmpty()

    Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.l)) {
        NumeralCard(
            value = if (isEmpty) Copy.InsightEmptyValue else Money.rub(state.visibleMonthlyRub()),
            caption = if (isEmpty) Copy.InsightEmptyCaption else Copy.InsightCaptionMonth,
            accent = !isEmpty,
        )

        if (isEmpty) {
            AccentQuoteCard(if (serverEmpty) Copy.InsightEmptyBody else Copy.InsightDismissedBody)
        } else {
            Text(
                text = Copy.InsightCaptionYear.format(Money.rub(state.visibleYearlyRub()), charges.size),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.testTag(TestTags.insightSummary),
            )
            Text(
                text = Copy.InsightEstimate,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.testTag(TestTags.insightNote),
            )
            ClusterPanel(caption = "Подписки") {
                Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.s)) {
                    result.charges.forEach { charge ->
                        SpendTile(
                            name = charge.name,
                            amountLabel = Money.rub(charge.monthlyRub),
                            share = result.shareOf(charge),
                            confirmed = when {
                                charge.id in state.confirmedChargeIds -> true
                                charge.id in state.rejectedChargeIds -> false
                                else -> null
                            },
                            icon = iconFor(charge.category),
                            onConfirm = { dispatch(AuditAction.ChargeConfirmed(charge.id)) },
                            onDismiss = { dispatch(AuditAction.ChargeDismissed(charge.id)) },
                            testTag = TestTags.charge(charge.id),
                        )
                    }
                }
            }
        }

        PrimaryButton(
            label = Copy.InsightCtaConnect,
            onClick = { dispatch(AuditAction.ConnectBankRequested) },
            testTag = TestTags.insightCta,
        )
        SecondaryButton(
            label = Copy.InsightCtaLater,
            onClick = { dispatch(AuditAction.ConnectLaterRequested) },
            testTag = TestTags.insightLater,
        )
    }
}

@Composable
fun ConnectBankScreen(state: AuditState, dispatch: Dispatch) {
    Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.l)) {
        Text(Copy.ConnectTitle, style = MaterialTheme.typography.headlineSmall)
        Text(Copy.ConnectBody, style = MaterialTheme.typography.bodySmall)
        ClusterPanel(caption = "Банк") {
            Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.s)) {
                Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.s)) {
                    IconTile(
                        icon = AppIcons.Bank,
                        label = "Банк 1",
                        selected = true,
                        marked = true,
                        testTag = "${TestTags.connectBankPrefix}bank_1",
                        onClick = { dispatch(AuditAction.BankSelected("bank_1")) },
                        modifier = Modifier.weight(1f),
                    )
                    IconTile(
                        icon = AppIcons.Bank,
                        label = "Банк 2",
                        selected = false,
                        marked = false,
                        testTag = "${TestTags.connectBankPrefix}bank_2",
                        onClick = { dispatch(AuditAction.BankSelected("bank_2")) },
                        modifier = Modifier.weight(1f),
                    )
                    Box(Modifier.weight(1f))
                }
            }
        }
        if (state.variant == Variant.Control) {
            SmallButton(
                label = Copy.InsightCtaLater,
                filled = false,
                onClick = { dispatch(AuditAction.SyncAcknowledged) },
                testTag = TestTags.insightLater,
            )
        }
    }
}

@Composable
fun SyncPendingScreen(state: AuditState, dispatch: Dispatch) {
    Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.l)) {
        NumeralCard(value = Copy.InsightEmptyValue, caption = Copy.InsightEmptyCaption)
        AccentQuoteCard(Copy.SyncBody)
        PrimaryButton(
            label = Copy.SyncCta,
            onClick = { dispatch(AuditAction.SyncAcknowledged) },
            testTag = TestTags.syncCta,
        )
    }
}
