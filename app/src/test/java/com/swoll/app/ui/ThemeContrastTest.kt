package com.swoll.app.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.swoll.app.ui.theme.HeroEnd
import com.swoll.app.ui.theme.HeroStart
import com.swoll.app.ui.theme.SwollDark
import com.swoll.app.ui.theme.SwollLight
import org.junit.Assert.assertTrue
import org.junit.Test

/** WCAG AA: 4.5:1 for body text. Covers every background/text pair the screens draw. */
class ThemeContrastTest {
    private fun ratio(a: Color, b: Color): Double {
        val (hi, lo) = listOf(a.luminance(), b.luminance()).sortedDescending()
        return (hi + 0.05) / (lo + 0.05)
    }

    private fun pairs(s: ColorScheme) = mapOf(
        "primary" to (s.primary to s.onPrimary),
        "primaryContainer" to (s.primaryContainer to s.onPrimaryContainer),
        "secondary" to (s.secondary to s.onSecondary),
        "secondaryContainer" to (s.secondaryContainer to s.onSecondaryContainer),
        "tertiary" to (s.tertiary to s.onTertiary),
        "tertiaryContainer" to (s.tertiaryContainer to s.onTertiaryContainer),
        "error" to (s.error to s.onError),
        "errorContainer" to (s.errorContainer to s.onErrorContainer),
        "surface" to (s.surface to s.onSurface),
        "surfaceVariant" to (s.surfaceVariant to s.onSurfaceVariant),
        "surfaceContainerHighest/onSurfaceVariant" to (s.surfaceContainerHighest to s.onSurfaceVariant),
        "surfaceContainer/onSurface" to (s.surfaceContainer to s.onSurface),
        "primary on surface" to (s.surface to s.primary),
        "primary on surfaceContainerHigh" to (s.surfaceContainerHigh to s.primary),
        "primary on surfaceContainerHighest" to (s.surfaceContainerHighest to s.primary),
        "secondary on surfaceContainerHighest" to (s.surfaceContainerHighest to s.secondary),
        "primary button on primaryContainer card" to (s.primaryContainer to s.primary),
        "error on surface" to (s.surface to s.error),
        "inverse" to (s.inverseSurface to s.inverseOnSurface),
    )

    private fun check(name: String, s: ColorScheme) = pairs(s).forEach { (role, p) ->
        val r = ratio(p.first, p.second)
        assertTrue("$name $role contrast %.2f".format(r), r >= 4.5)
    }

    @Test fun lightSchemeMeetsAA() = check("light", SwollLight)

    @Test fun darkSchemeMeetsAA() = check("dark", SwollDark)

    @Test fun heroGradientEndsMeetAAWithWhite() {
        assertTrue(ratio(HeroStart, Color.White) >= 4.5)
        assertTrue(ratio(HeroEnd, Color.White) >= 4.5)
    }
}
