package ru.moneyaudit.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import ru.moneyaudit.audit.AuditAction
import ru.moneyaudit.audit.AuditState
import ru.moneyaudit.audit.Copy
import ru.moneyaudit.audit.ScreenStep
import ru.moneyaudit.di.AppGraph
import ru.moneyaudit.ui.components.AppIcons
import ru.moneyaudit.ui.components.HeaderRow
import ru.moneyaudit.ui.theme.AppSpacing
import ru.moneyaudit.ui.theme.AppTheme
import ru.moneyaudit.ui.theme.LocalAppColors

/** render(state): навигация — производная от state, отдельного роутера нет. */
@Composable
fun AppRoot(graph: AppGraph, modifier: Modifier = Modifier) {
    AppTheme {
        val state by graph.store.state.collectAsState()
        LaunchedEffect(Unit) { graph.start() }
        AppContent(state = state, dispatch = graph::dispatch, modifier = modifier)
    }
}

/** render(state) без DI и без корутин: UI-тесты рендерят те же экраны, что и приложение. */
@Composable
fun AppContent(
    state: AuditState,
    dispatch: Dispatch,
    modifier: Modifier = Modifier,
) {
    val colors = LocalAppColors.current
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.base)
            .padding(AppSpacing.l)
            .verticalScroll(rememberScrollState())
            .testTag(TestTagsRoot.root),
        verticalArrangement = Arrangement.spacedBy(AppSpacing.xl),
    ) {
        HeaderRow(title = Copy.AppName, icon = AppIcons.Settings, onIconClick = {})

        when (state.step) {
            ScreenStep.Welcome -> WelcomeScreen(state, dispatch)
            ScreenStep.QuickAudit -> QuickAuditScreen(state, dispatch)
            ScreenStep.Insight -> InsightCardScreen(state, dispatch)
            ScreenStep.ConnectBank -> ConnectBankScreen(state, dispatch)
            ScreenStep.SyncPending -> SyncPendingScreen(state, dispatch)
        }
    }
}

object TestTagsRoot {
    const val root = "app-root"
}
