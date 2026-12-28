package ru.moneyaudit

import androidx.compose.ui.window.ComposeUIViewController
import platform.UIKit.UIViewController
import ru.moneyaudit.ab.Variant
import ru.moneyaudit.di.AppGraphFactory
import ru.moneyaudit.di.OpenedApp
import ru.moneyaudit.ui.screens.AppRoot

/**
 * iOS host-scaffolding: 4 строки по существу.
 * Обязателен, потому что ComposeUIViewController недоступен из commonMain.
 */
private val opened: OpenedApp = AppGraphFactory().open(
    AppInfo(
        platform = "ios",
        appVersion = "1.0.0",
        locale = "ru-RU",
        installId = "ios-demo-install",
        sessionId = "ios-demo-session",
        forceVariant = Variant.Candidate,
    ),
)

fun MainViewController(): UIViewController = ComposeUIViewController {
    AppRoot(graph = opened.graph)
}
