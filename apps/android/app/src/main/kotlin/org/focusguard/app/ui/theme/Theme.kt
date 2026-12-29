package org.focusguard.app.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Contrast ratios are listed in docs/architecture/design-system.md.
private val Navy = Color(0xFF0A1222)
private val NavyRaised = Color(0xFF131F36)
private val NavySelected = Color(0xFF1D3358)
private val Blue = Color(0xFF4C9BFF)
private val OnBlue = Color(0xFF06101F)
private val Ink = Color(0xFFEAF0FB)
private val InkMuted = Color(0xFFA9B6CE)
private val Outline = Color(0xFF66789A)
private val Notice = Color(0xFFFFC79A)
private val Pale = Color(0xFFD6E6FF)

/** Every colour of the interface comes from here. */
internal val palette =
    setOf(Navy, NavyRaised, NavySelected, Blue, OnBlue, Ink, InkMuted, Outline, Notice, Pale, Color.Black)

/**
 * Every role is set, even those no screen asks for by name: Material takes dialogs, menus and
 * sheets from some of them, and a role left out keeps Material's own greys and purples.
 */
internal val colors =
    darkColorScheme(
        primary = Blue,
        onPrimary = OnBlue,
        // Material takes the selected navigation label from here.
        secondary = Blue,
        onSecondary = OnBlue,
        secondaryContainer = NavySelected,
        onSecondaryContainer = Pale,
        primaryContainer = NavySelected,
        onPrimaryContainer = Pale,
        inversePrimary = NavySelected,
        tertiary = Blue,
        onTertiary = OnBlue,
        tertiaryContainer = NavySelected,
        onTertiaryContainer = Pale,
        background = Navy,
        onBackground = Ink,
        surface = Navy,
        onSurface = Ink,
        onSurfaceVariant = InkMuted,
        // Material picks the text colour from the background's colour: no role that is read with
        // other text than the cards' may share their navy.
        surfaceVariant = NavySelected,
        surfaceTint = Blue,
        surfaceDim = Navy,
        surfaceBright = NavySelected,
        inverseSurface = Ink,
        inverseOnSurface = Navy,
        surfaceContainerLowest = Navy,
        surfaceContainerLow = NavyRaised,
        surfaceContainer = NavyRaised,
        // Dialogs.
        surfaceContainerHigh = NavyRaised,
        surfaceContainerHighest = NavyRaised,
        outline = Outline,
        outlineVariant = NavySelected,
        // A warm notice, not an alarming red: errors here are never the user's fault.
        error = Notice,
        onError = OnBlue,
        errorContainer = NavySelected,
        onErrorContainer = Notice,
        scrim = Color.Black,
    )
        // Roles darkColorScheme does not take: they keep the same look in any theme.
        .copy(
            primaryFixed = Pale,
            primaryFixedDim = Blue,
            onPrimaryFixed = OnBlue,
            onPrimaryFixedVariant = NavySelected,
            secondaryFixed = Pale,
            secondaryFixedDim = Blue,
            onSecondaryFixed = OnBlue,
            onSecondaryFixedVariant = NavySelected,
            tertiaryFixed = Pale,
            tertiaryFixedDim = Blue,
            onTertiaryFixed = OnBlue,
            onTertiaryFixedVariant = NavySelected,
        )

private val shapes =
    Shapes(
        small = RoundedCornerShape(12.dp),
        medium = RoundedCornerShape(20.dp),
        large = RoundedCornerShape(28.dp),
    )

private val typography =
    Typography(
        // Tabular figures keep the countdown from shifting every second.
        displayLarge =
            TextStyle(
                fontSize = 56.sp,
                lineHeight = 64.sp,
                fontWeight = FontWeight.Light,
                fontFeatureSettings = "tnum",
            ),
        headlineMedium =
            TextStyle(fontSize = 28.sp, lineHeight = 36.sp, fontWeight = FontWeight.SemiBold),
        titleMedium =
            TextStyle(fontSize = 18.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold),
        bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 24.sp),
        bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 21.sp),
        labelLarge = TextStyle(fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
        labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
    )

/** Dark only for now: the brand direction is navy, and one theme is easier to keep accessible. */
@Composable
fun FocusGuardTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = colors,
        shapes = shapes,
        typography = typography,
        content = content,
    )
}
