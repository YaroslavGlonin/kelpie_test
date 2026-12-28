package ru.moneyaudit.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ru.moneyaudit.ui.theme.AppRadii
import ru.moneyaudit.ui.theme.AppSpacing
import ru.moneyaudit.ui.theme.LocalAppColors

/** Подпись группы читается до плиток: в референсе она снизу — там она работает хуже. */
@Composable
fun ClusterPanel(
    caption: String,
    content: @Composable () -> Unit,
) {
    val colors = LocalAppColors.current
    Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.s)) {
        Text(
            text = caption,
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.testTag(TestTags.clusterCaption),
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.panel, RoundedCornerShape(AppRadii.panel))
                .padding(AppSpacing.m),
        ) {
            content()
        }
    }
}

@Composable
fun IconTile(
    icon: AppIcon,
    label: String,
    selected: Boolean,
    marked: Boolean,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalAppColors.current
    val shape = RoundedCornerShape(AppRadii.tile)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(84.dp)
            .background(if (selected) colors.tileSelected else colors.tile, shape)
            .border(
                width = if (selected) 1.5.dp else 1.dp,
                shape = shape,
                color = if (selected) colors.accent else colors.outline,
            )
            .clickable(onClick = onClick)
            .testTag(testTag),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
            AppIconView(
                icon = icon,
                tint = if (selected) colors.textPrimary else colors.textSecondary,
                modifier = Modifier.size(24.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = if (selected) colors.textPrimary else colors.textSecondary,
            )
        }
        if (marked) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(AppSpacing.xs)
                    .size(8.dp)
                    .background(colors.accent, CircleShape)
                    .testTag("$testTag-marked"),
            )
        }
    }
}

/** Семантика декоративных точек из референса переопределена: точки = прогресс шага. */
@Composable
fun ProgressDots(total: Int, done: Int) {
    val colors = LocalAppColors.current
    Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.s)) {
        repeat(total) { index ->
            Box(
                modifier = Modifier
                    .size(if (index < done) 10.dp else 8.dp)
                    .background(if (index < done) colors.accent else colors.outline, CircleShape)
                    .testTag(TestTags.dot(index)),
            )
        }
    }
}

/** Большой циферблат как «05 THURSDAY» в референсе: цифра доминирует, подпись вторична. */
@Composable
fun NumeralCard(value: String, caption: String, accent: Boolean = false) {
    val colors = LocalAppColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.panel, RoundedCornerShape(AppRadii.panel))
            .padding(AppSpacing.l)
            .testTag(TestTags.numeral),
        verticalArrangement = Arrangement.spacedBy(AppSpacing.xs),
    ) {
        Text(
            text = value,
            style = MaterialTheme.typography.displayLarge,
            fontWeight = FontWeight.Light,
            color = if (accent) colors.accentText else colors.textPrimary,
        )
        Text(text = caption, style = MaterialTheme.typography.bodySmall)
    }
}

/** Карточка с коралловыми кавычками из референса — объяснение правила. */
@Composable
fun AccentQuoteCard(text: String) {
    val colors = LocalAppColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.panel, RoundedCornerShape(AppRadii.panel))
            .padding(AppSpacing.l)
            .testTag(TestTags.quote),
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.m),
    ) {
        Text(text = "\u201C", style = MaterialTheme.typography.headlineSmall, color = colors.accent)
        Text(text = text, style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary)
        Text(text = "\u201D", style = MaterialTheme.typography.headlineSmall, color = colors.accent)
    }
}

/** Плитка расхода: название, сумма, доля в общем расходе, состояния подтверждения. */
@Composable
fun SpendTile(
    name: String,
    amountLabel: String,
    share: Float,
    confirmed: Boolean?,
    icon: AppIcon,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    testTag: String,
) {
    val colors = LocalAppColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.tile, RoundedCornerShape(AppRadii.tile))
            .padding(AppSpacing.m)
            .testTag(testTag),
        verticalArrangement = Arrangement.spacedBy(AppSpacing.s),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpacing.m)) {
            AppIconView(icon = icon, tint = colors.textSecondary, modifier = Modifier.size(20.dp))
            Text(
                text = name,
                style = MaterialTheme.typography.bodyMedium,
                color = if (confirmed == false) colors.rejected else colors.textPrimary,
            )
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterEnd) {
                Text(
                    text = amountLabel,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (confirmed == false) colors.rejected else colors.accentText,
                )
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(3.dp)
                .background(colors.outline, CircleShape),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(share.coerceIn(0.02f, 1f))
                    .height(3.dp)
                    .background(if (confirmed == false) colors.rejected else colors.accent, CircleShape)
                    .testTag("$testTag-bar"),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.s)) {
            SmallButton(label = "Моя подписка", filled = confirmed == true, onClick = onConfirm, testTag = "$testTag-confirm")
            SmallButton(label = "Не моё", filled = confirmed == false, onClick = onDismiss, testTag = "$testTag-dismiss")
        }
    }
}

@Composable
fun SmallButton(
    label: String,
    filled: Boolean,
    onClick: () -> Unit,
    testTag: String,
) {
    val colors = LocalAppColors.current
    Box(
        modifier = Modifier
            .background(if (filled) colors.tileSelected else colors.panel, RoundedCornerShape(AppRadii.button))
            .border(1.dp, if (filled) colors.accent else colors.outline, RoundedCornerShape(AppRadii.button))
            .clickable(onClick = onClick)
            .padding(horizontal = AppSpacing.m, vertical = AppSpacing.s)
            .testTag(testTag),
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
fun PrimaryButton(label: String, onClick: () -> Unit, enabled: Boolean = true, testTag: String) {
    val colors = LocalAppColors.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (enabled) colors.accent else colors.tile, RoundedCornerShape(AppRadii.button))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = AppSpacing.l)
            .testTag(testTag),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = if (enabled) colors.base else colors.textSecondary)
    }
}

@Composable
fun SecondaryButton(label: String, onClick: () -> Unit, testTag: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = AppSpacing.m)
            .testTag(testTag),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
fun HeaderRow(title: String, icon: AppIcon, onIconClick: () -> Unit) {
    val colors = LocalAppColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(text = title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.testTag(TestTags.header))
        AppIconView(
            icon = icon,
            tint = colors.textSecondary,
            modifier = Modifier
                .size(24.dp)
                .clickable(onClick = onIconClick)
                .testTag(TestTags.settings),
        )
    }
}

object TestTags {
    const val header = "header"
    const val settings = "header-settings"
    const val clusterCaption = "cluster-caption"
    const val numeral = "numeral-card"
    const val quote = "quote-card"
    const val welcomeCta = "welcome-cta"
    const val welcomeSecondary = "welcome-secondary"
    const val auditNext = "audit-submit"
    const val auditRetry = "audit-retry"
    const val insightCta = "insight-cta"
    const val insightLater = "insight-later"
    const val insightChargePrefix = "charge-"
    const val connectBankPrefix = "connect-bank-"
    const val syncCta = "sync-acknowledge"
    const val loading = "flow-loading"
    const val error = "flow-error"
    const val insightSummary = "insight-summary"
    const val insightNote = "insight-estimate-note"

    fun dot(index: Int): String = "progress-dot-$index"
    fun tile(optionId: String): String = "tile-$optionId"
    fun charge(chargeId: String): String = "$insightChargePrefix$chargeId"
}
