package ru.moneyaudit

import ru.moneyaudit.ab.Variant
import ru.moneyaudit.data.mock.MockProfile

/**
 * Всё, что знает хост о платформе — строки и выбор мока. Никакой платформенной логики внутри приложения.
 * installId в проде берётся из Keychain/Keystore; здесь его передаёт хост (см. README, раздел ограничений).
 */
data class AppInfo(
    val platform: String,
    val appVersion: String,
    val locale: String,
    val installId: String,
    val sessionId: String,
    val mockProfile: MockProfile = MockProfile.Success,
    val forceVariant: Variant? = null,
)
