package ru.moneyaudit.android

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import ru.moneyaudit.AppInfo
import ru.moneyaudit.ab.Variant
import ru.moneyaudit.di.AppGraphFactory
import ru.moneyaudit.di.OpenedApp
import ru.moneyaudit.ui.screens.AppRoot

/**
 * Android host-scaffolding: точка входа, обязательная AGP 9+.
 * Прикладной логики здесь нет — только сборка графа и render(state).
 */
class MainActivity : ComponentActivity() {

    private lateinit var opened: OpenedApp

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        opened = AppGraphFactory().open(
            AppInfo(
                platform = "android",
                appVersion = "1.0.0",
                locale = "ru-RU",
                installId = "android-demo-install",
                sessionId = "android-demo-session",
                forceVariant = Variant.Candidate,
            ),
        )

        setContent {
            AppRoot(graph = opened.graph)
        }
    }

    override fun onDestroy() {
        opened.close()
        super.onDestroy()
    }
}
