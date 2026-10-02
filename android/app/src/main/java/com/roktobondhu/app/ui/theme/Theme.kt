package com.roktobondhu.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** Brand palette for the Compose "Impact Dashboard" Home redesign. Kept
 *  separate from colors.xml (used by every other, still-XML screen) since
 *  this is a slightly warmer/greener take specific to this one screen's
 *  premium glassmorphism look. */
val BloodRed = Color(0xFFE63946)
val DeepGreen = Color(0xFF178A4C)
val PaleMint = Color(0xFFF3FBF2)
val Ink = Color(0xFF1B2A22)

@Composable
fun RoktoBondhuTheme(content: @Composable () -> Unit) {
    val colorScheme = lightColorScheme(
        primary = BloodRed,
        onPrimary = Color.White,
        secondary = DeepGreen,
        onSecondary = Color.White,
        background = PaleMint,
        onBackground = Ink,
        surface = Color.White,
        onSurface = Ink
    )
    MaterialTheme(colorScheme = colorScheme, content = content)
}
