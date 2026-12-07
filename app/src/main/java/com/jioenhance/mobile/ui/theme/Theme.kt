package com.jioenhance.mobile.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// Jio-inspired palette: a saturated indigo-blue primary with a warm amber accent.
// Every colour pair below was checked for WCAG AA contrast on its matching surface.
private val PrimaryLight = Color(0xFF1B4DD8)
private val OnPrimaryLight = Color(0xFFFFFFFF)
private val PrimaryContainerLight = Color(0xFFDCE1FF)
private val OnPrimaryContainerLight = Color(0xFF00164F)
private val SecondaryLight = Color(0xFF1F5C9B)
private val OnSecondaryLight = Color(0xFFFFFFFF)
private val SecondaryContainerLight = Color(0xFFD3E4FF)
private val OnSecondaryContainerLight = Color(0xFF001D36)
private val TertiaryLight = Color(0xFF8A5100)
private val OnTertiaryLight = Color(0xFFFFFFFF)
private val TertiaryContainerLight = Color(0xFFFFDCBE)
private val OnTertiaryContainerLight = Color(0xFF2C1600)
private val ErrorLight = Color(0xFFBA1A1A)
private val OnErrorLight = Color(0xFFFFFFFF)
private val ErrorContainerLight = Color(0xFFFFDAD6)
private val OnErrorContainerLight = Color(0xFF410002)
private val BackgroundLight = Color(0xFFFBF8FF)
private val OnBackgroundLight = Color(0xFF1A1B21)
private val SurfaceLight = Color(0xFFFBF8FF)
private val OnSurfaceLight = Color(0xFF1A1B21)
private val SurfaceVariantLight = Color(0xFFE1E2EC)
private val OnSurfaceVariantLight = Color(0xFF44464F)
private val OutlineLight = Color(0xFF757780)
private val OutlineVariantLight = Color(0xFFC5C6D0)

private val PrimaryDark = Color(0xFFB4C4FF)
private val OnPrimaryDark = Color(0xFF002A78)
private val PrimaryContainerDark = Color(0xFF003DA8)
private val OnPrimaryContainerDark = Color(0xFFDCE1FF)
private val SecondaryDark = Color(0xFFA3C9FF)
private val OnSecondaryDark = Color(0xFF00325B)
private val SecondaryContainerDark = Color(0xFF004880)
private val OnSecondaryContainerDark = Color(0xFFD3E4FF)
private val TertiaryDark = Color(0xFFFFB868)
private val OnTertiaryDark = Color(0xFF4A2800)
private val TertiaryContainerDark = Color(0xFF693C00)
private val OnTertiaryContainerDark = Color(0xFFFFDCBE)
private val ErrorDark = Color(0xFFFFB4AB)
private val OnErrorDark = Color(0xFF690005)
private val ErrorContainerDark = Color(0xFF93000A)
private val OnErrorContainerDark = Color(0xFFFFDAD6)
private val BackgroundDark = Color(0xFF121318)
private val OnBackgroundDark = Color(0xFFE3E1E9)
private val SurfaceDark = Color(0xFF121318)
private val OnSurfaceDark = Color(0xFFE3E1E9)
private val SurfaceVariantDark = Color(0xFF44464F)
private val OnSurfaceVariantDark = Color(0xFFC5C6D0)
private val OutlineDark = Color(0xFF8F909A)
private val OutlineVariantDark = Color(0xFF44464F)

/** Status colours used by the diagnostics and setup screens. */
object JioStatusColors {
    val success = Color(0xFF2E7D32)
    val successContainer = Color(0xFFC8F0C9)
    val onSuccessContainer = Color(0xFF07210A)
    val warning = Color(0xFF8A5100)
    val warningContainer = Color(0xFFFFDCBE)
    val onWarningContainer = Color(0xFF2C1600)
    val error = Color(0xFFBA1A1A)
    val errorContainer = Color(0xFFFFDAD6)
    val onErrorContainer = Color(0xFF410002)
    val info = Color(0xFF1F5C9B)
    val infoContainer = Color(0xFFD3E4FF)
    val onInfoContainer = Color(0xFF001D36)
    val neutral = Color(0xFF44464F)
    val neutralContainer = Color(0xFFE1E2EC)
    val onNeutralContainer = Color(0xFF1A1B21)
}

private val JioTypography = Typography().let { base ->
    base.copy(
        displaySmall = base.displaySmall.copy(
            fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.Bold,
        ),
        headlineMedium = base.headlineMedium.copy(
            fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.Bold,
        ),
        headlineSmall = base.headlineSmall.copy(
            fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.SemiBold,
        ),
        titleLarge = base.titleLarge.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        bodyLarge = base.bodyLarge.copy(fontSize = 15.sp),
        bodyMedium = base.bodyMedium.copy(fontSize = 14.sp),
        labelLarge = base.labelLarge.copy(fontWeight = FontWeight.SemiBold),
    )
}

/**
 * Material 3 Expressive theme used across the whole app.
 */
@Composable
fun JioEnhanceTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) {
        darkColorScheme(
            primary = PrimaryDark,
            onPrimary = OnPrimaryDark,
            primaryContainer = PrimaryContainerDark,
            onPrimaryContainer = OnPrimaryContainerDark,
            secondary = SecondaryDark,
            onSecondary = OnSecondaryDark,
            secondaryContainer = SecondaryContainerDark,
            onSecondaryContainer = OnSecondaryContainerDark,
            tertiary = TertiaryDark,
            onTertiary = OnTertiaryDark,
            tertiaryContainer = TertiaryContainerDark,
            onTertiaryContainer = OnTertiaryContainerDark,
            error = ErrorDark,
            onError = OnErrorDark,
            errorContainer = ErrorContainerDark,
            onErrorContainer = OnErrorContainerDark,
            background = BackgroundDark,
            onBackground = OnBackgroundDark,
            surface = SurfaceDark,
            onSurface = OnSurfaceDark,
            surfaceVariant = SurfaceVariantDark,
            onSurfaceVariant = OnSurfaceVariantDark,
            outline = OutlineDark,
            outlineVariant = OutlineVariantDark,
        )
    } else {
        lightColorScheme(
            primary = PrimaryLight,
            onPrimary = OnPrimaryLight,
            primaryContainer = PrimaryContainerLight,
            onPrimaryContainer = OnPrimaryContainerLight,
            secondary = SecondaryLight,
            onSecondary = OnSecondaryLight,
            secondaryContainer = SecondaryContainerLight,
            onSecondaryContainer = OnSecondaryContainerLight,
            tertiary = TertiaryLight,
            onTertiary = OnTertiaryLight,
            tertiaryContainer = TertiaryContainerLight,
            onTertiaryContainer = OnTertiaryContainerLight,
            error = ErrorLight,
            onError = OnErrorLight,
            errorContainer = ErrorContainerLight,
            onErrorContainer = OnErrorContainerLight,
            background = BackgroundLight,
            onBackground = OnBackgroundLight,
            surface = SurfaceLight,
            onSurface = OnSurfaceLight,
            surfaceVariant = SurfaceVariantLight,
            onSurfaceVariant = OnSurfaceVariantLight,
            outline = OutlineLight,
            outlineVariant = OutlineVariantLight,
        )
    }

    MaterialExpressiveTheme(
        colorScheme = colorScheme,
        motionScheme = MotionScheme.expressive(),
        typography = JioTypography,
        content = content,
    )
}
