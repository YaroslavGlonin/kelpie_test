package ru.moneyaudit.ui

import kotlin.test.Test
import kotlin.test.assertTrue
import ru.moneyaudit.ui.theme.AppColors
import ru.moneyaudit.ui.theme.AppContrast
import ru.moneyaudit.ui.theme.DarkPalette

/**
 * Контраст проверяется числом, а не мнением: WCAG AA для обычного текста — 4.5:1.
 * Тест держит палитру в рамках, когда токены правят под референс.
 */
class ThemeContrastTest {

    private val palette: AppColors = DarkPalette

    private val requiredPairs = listOf(
        "primary text on base" to (palette.textPrimary to palette.base),
        "primary text on panel" to (palette.textPrimary to palette.panel),
        "primary text on tile" to (palette.textPrimary to palette.tile),
        "secondary text on base" to (palette.textSecondary to palette.base),
        "secondary text on panel" to (palette.textSecondary to palette.panel),
        "secondary text on tile" to (palette.textSecondary to palette.tile),
        "accent text on panel" to (palette.accentText to palette.panel),
        "accent text on base" to (palette.accentText to palette.base),
        "label on base" to (palette.textPrimary to palette.base),
        "button label on accent" to (palette.base to palette.accent),
    )

    @Test
    fun `every text pairing meets wcag aa`() {
        requiredPairs.forEach { (name, pair) ->
            val ratio = AppContrast.ratio(pair.first, pair.second)
            assertTrue(ratio >= 4.5, "$name is $ratio, expected >= 4.5")
        }
    }

    @Test
    fun `rejected state is dimmed but still readable`() {
        val ratio = AppContrast.ratio(palette.rejected, palette.tile)
        assertTrue(ratio >= 3.0, "rejected on tile is $ratio, expected >= 3.0")
    }

    @Test
    fun `selected tile is distinguishable from an idle tile`() {
        val ratio = AppContrast.ratio(palette.tileSelected, palette.tile)
        assertTrue(ratio >= 1.2, "tile states differ by $ratio, expected >= 1.2")
    }

    @Test
    fun `secondary text was raised above the reference value`() {
        // В референсе вторичный текст на тёмной панели около 4.2:1 — мы поднимаем до AA.
        assertTrue(AppContrast.ratio(palette.textSecondary, palette.panel) >= 4.5)
    }
}
