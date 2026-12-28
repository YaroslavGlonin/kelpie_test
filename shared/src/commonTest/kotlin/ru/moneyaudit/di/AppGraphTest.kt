package ru.moneyaudit.di

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import ru.moneyaudit.AppInfo
import ru.moneyaudit.ab.Variant
import ru.moneyaudit.audit.AuditAction
import ru.moneyaudit.data.mock.MockProfile

/**
 * Проверка composition root: Koin разрешает весь граф без ленивых сюрпризов,
 * UI не получает зависимости из контейнера, эффекты доходят до реального Ktor-мока.
 */
class AppGraphTest {

    private fun info(installId: String, variant: Variant?) = AppInfo(
        platform = "test",
        appVersion = "1.0.0",
        locale = "ru-RU",
        installId = installId,
        sessionId = "session-$installId",
        mockProfile = MockProfile.Success,
        forceVariant = variant,
    )

    @Test
    fun `graph resolves without missing bindings`() {
        val opened = AppGraphFactory().open(info("install-di", Variant.Candidate))

        assertNotNull(opened.graph.store)
        assertNotNull(opened.graph.tracker)
        assertEquals("install-di", opened.graph.store.state.value.installId)
        assertEquals(emptyList(), opened.graph.eventSink.names())
        opened.close()
    }

    @Test
    fun `graph start runs the whole cycle through the real ktor mock engine`() = runTest {
        val opened = AppGraphFactory().open(info("install-di", Variant.Candidate))
        opened.graph.start()

        awaitEvents(opened, "install_opened", "experiment_assigned")
        assertEquals("B", opened.graph.tracker.currentVariant())
        assertEquals(Variant.Candidate, opened.graph.store.state.value.variant)
        assertEquals(ScreenOf.welcome, opened.graph.store.state.value.step.name.lowercase())
        opened.close()
    }

    @Test
    fun `two graphs do not share state`() = runTest {
        val first = AppGraphFactory().open(info("install-a", Variant.Candidate))
        val second = AppGraphFactory().open(info("install-b", Variant.Control))

        first.graph.start()
        second.graph.start()

        awaitEvents(first, "experiment_assigned")
        awaitEvents(second, "experiment_assigned")

        assertEquals("B", first.graph.tracker.currentVariant())
        assertEquals("A", second.graph.tracker.currentVariant())
        assertEquals("install-a", first.graph.eventSink.propertiesOf("install_opened").getValue("install_id"))
        assertEquals("install-b", second.graph.eventSink.propertiesOf("install_opened").getValue("install_id"))

        first.close()
        second.close()
    }

    @Test
    fun `start is idempotent so a host cannot double-dispatch install_opened`() = runTest {
        val opened = AppGraphFactory().open(info("install-di", Variant.Candidate))
        opened.graph.start()
        opened.graph.start()
        opened.graph.dispatch(AuditAction.AppOpened)

        // Второй start() не должен породить второе install_opened; явный dispatch — должен.
        awaitCount(opened, "install_opened", 2)
        opened.close()
    }

    private suspend fun awaitCount(opened: OpenedApp, name: String, expected: Int) {
        withContext(Dispatchers.Default) {
            repeat(200) {
                if (opened.graph.eventSink.names().count { it == name } == expected) return@withContext
                kotlinx.coroutines.delay(25L)
            }
            assertEquals(expected, opened.graph.eventSink.names().count { it == name }, "event count: $name")
        }
    }

    private suspend fun awaitEvents(opened: OpenedApp, vararg names: String) {
        // Ktor MockEngine работает на реальном диспетчере: ждём фактического завершения цикла.
        withContext(Dispatchers.Default) {
            repeat(200) {
                if (names.all { opened.graph.eventSink.names().contains(it) }) return@withContext
                kotlinx.coroutines.delay(25L)
            }
            assertTrue(names.all { opened.graph.eventSink.names().contains(it) }, "missing events: ${names.toList()}")
        }
    }
}

private object ScreenOf {
    const val welcome = "welcome"
}
