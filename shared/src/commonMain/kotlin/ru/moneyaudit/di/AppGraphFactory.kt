package ru.moneyaudit.di

import org.koin.core.KoinApplication
import org.koin.dsl.koinApplication
import ru.moneyaudit.AppInfo

/**
 * Кoin используется один раз — на входе в приложение. Экраны не вызывают inject().
 * koinApplication (не startKoin) изолирует граф, чтобы тесты не делили глобальное состояние.
 */
class AppGraphFactory {
    fun open(appInfo: AppInfo): OpenedApp {
        val application: KoinApplication = koinApplication {
            modules(appModule(appInfo))
        }
        return OpenedApp(application = application, graph = application.koin.get())
    }
}

class OpenedApp(
    private val application: KoinApplication,
    val graph: AppGraph,
) {
    fun close() {
        graph.stop()
        application.koin.close()
    }
}
