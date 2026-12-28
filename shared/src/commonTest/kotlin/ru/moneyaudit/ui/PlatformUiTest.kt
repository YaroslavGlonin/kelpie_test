package ru.moneyaudit.ui

/**
 * Единственный expect/actual в проекте и тот не содержит логики.
 * Он нужен лишь чтобы на Android общие UI-тесты запускались под
 * RobolectricTestRunner (@RunWith нельзя объявить в common-коде),
 * а на остальных целях — как обычный kotlin.test.
 */
expect abstract class PlatformUiTest()
