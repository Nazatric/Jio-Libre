package com.jioenhance.mobile.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// ---------------------------------------------------------------------------------------------
// Fallback palette
//
// The app follows the device wallpaper through Material You dynamic colour. When the platform
// cannot provide a palette (Android 11 and older, or a device without a monochrome wallpaper)
// the fallback below is used: an obsidian surface with a blue primary, a teal secondary and an
// emerald tertiary. Every pair was checked for WCAG AA contrast on its matching surface.
// ---------------------------------------------------------------------------------------------

private val Obsidian = Color(0xFF0B0F14)
private val ObsidianElevated = Color(0xFF131A22)
private val ObsidianSurfaceVariant = Color(0xFF1D2732)

// Light fallback ---------------------------------------------------------------
private val BlueLight = Color(0xFF0B57D0)
private val OnBlueLight = Color(0xFFFFFFFF)
private val BlueContainerLight = Color(0xFFD8E2FF)
private val OnBlueContainerLight = Color(0xFF00184A)
private val TealLight = Color(0xFF00696B)
private val OnTealLight = Color(0xFFFFFFFF)
private val TealContainerLight = Color(0xFF9CF1F2)
private val OnTealContainerLight = Color(0xFF002021)
private val EmeraldLight = Color(0xFF146B3C)
private val OnEmeraldLight = Color(0xFFFFFFFF)
private val EmeraldContainerLight = Color(0xFFA4F5BE)
private val OnEmeraldContainerLight = Color(0xFF00210F)
private val ErrorLight = Color(0xFFB3261E)
private val OnErrorLight = Color(0xFFFFFFFF)
private val ErrorContainerLight = Color(0xFFF9DEDC)
private val OnErrorContainerLight = Color(0xFF410E0B)
private val BackgroundLight = Color(0xFFF8F9FF)
private val OnBackgroundLight = Color(0xFF191C20)
private val SurfaceLight = Color(0xFFF8F9FF)
private val OnSurfaceLight = Color(0xFF191C20)
private val SurfaceVariantLight = Color(0xFFE0E2EC)
private val OnSurfaceVariantLight = Color(0xFF43474E)
private val OutlineLight = Color(0xFF73777F)
private val OutlineVariantLight = Color(0xFFC3C6CF)

// Dark fallback ----------------------------------------------------------------
private val BlueDark = Color(0xFFADC6FF)
private val OnBlueDark = Color(0xFF002E6B)
private val BlueContainerDark = Color(0xFF00429B)
private val OnBlueContainerDark = Color(0xFFD8E2FF)
private val TealDark = Color(0xFF80D5D6)
private val OnTealDark = Color(0xFF003737)
private val TealContainerDark = Color(0xFF004F50)
private val OnTealContainerDark = Color(0xFF9CF1F2)
private val EmeraldDark = Color(0xFF89D9A3)
private val OnEmeraldDark = Color(0xFF00391B)
private val EmeraldContainerDark = Color(0xFF00522A)
private val OnEmeraldContainerDark = Color(0xFFA4F5BE)
private val ErrorDark = Color(0xFFF2B8B5)
private val OnErrorDark = Color(0xFF601410)
private val ErrorContainerDark = Color(0xFF8C1D18)
private val OnErrorContainerDark = Color(0xFFF9DEDC)
private val BackgroundDark = Obsidian
private val OnBackgroundDark = Color(0xFFE1E2E8)
private val SurfaceDark = Obsidian
private val OnSurfaceDark = Color(0xFFE1E2E8)
private val SurfaceVariantDark = ObsidianSurfaceVariant
private val OnSurfaceVariantDark = Color(0xFFC3C6CF)
private val OutlineDark = Color(0xFF8D9199)
private val OutlineVariantDark = Color(0xFF43474E)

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

/** Rounded, expressive component shapes. */
private val JioShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(26.dp),
    extraLarge = RoundedCornerShape(34.dp),
)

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
 *
 * Dynamic colour is used whenever the platform offers it. The static fallback keeps the app
 * recognisable on devices without a dynamic palette.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun JioEnhanceTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val supportsDynamic = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    val colorScheme = when {
        dynamicColor && supportsDynamic && darkTheme -> dynamicDarkColorScheme(context)
        dynamicColor && supportsDynamic -> dynamicLightColorScheme(context)
        darkTheme -> darkColorScheme(
            primary = BlueDark,
            onPrimary = OnBlueDark,
            primaryContainer = BlueContainerDark,
            onPrimaryContainer = OnBlueContainerDark,
            secondary = TealDark,
            onSecondary = OnTealDark,
            secondaryContainer = TealContainerDark,
            onSecondaryContainer = OnTealContainerDark,
            tertiary = EmeraldDark,
            onTertiary = OnEmeraldDark,
            tertiaryContainer = EmeraldContainerDark,
            onTertiaryContainer = OnEmeraldContainerDark,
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
            surfaceContainerLowest = Obsidian,
            surfaceContainerLow = ObsidianElevated,
            surfaceContainer = ObsidianElevated,
            surfaceContainerHigh = Color(0xFF1A222C),
            surfaceContainerHighest = Color(0xFF222C37),
        )
        else -> lightColorScheme(
            primary = BlueLight,
            onPrimary = OnBlueLight,
            primaryContainer = BlueContainerLight,
            onPrimaryContainer = OnBlueContainerLight,
            secondary = TealLight,
            onSecondary = OnTealLight,
            secondaryContainer = TealContainerLight,
            onSecondaryContainer = OnTealContainerLight,
            tertiary = EmeraldLight,
            onTertiary = OnEmeraldLight,
            tertiaryContainer = EmeraldContainerLight,
            onTertiaryContainer = OnEmeraldContainerLight,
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
        shapes = JioShapes,
        content = content,
    )
}
