package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape

@Immutable
data class IdeExtendedColors(
  val success: Color,
  val successBg: Color,
  val warning: Color,
  val warningBg: Color,
  val danger: Color,
  val dangerBg: Color,
  val info: Color,
  val infoBg: Color,
  val codeBg: Color,
  val gutterBg: Color,
  val surface2: Color,
  val surface3: Color,
  val border: Color,
  val textMuted: Color,
  val textSoft: Color,
  val tokKeyword: Color,
  val tokString: Color,
  val tokNumber: Color,
  val tokComment: Color,
  val tokTag: Color,
  val tokAttr: Color,
  val tokVar: Color,
)

private val DarkIdeColors =
  IdeExtendedColors(
    success = DarkSuccess,
    successBg = DarkSuccessBg,
    warning = DarkWarning,
    warningBg = DarkWarningBg,
    danger = DarkDanger,
    dangerBg = DarkDangerBg,
    info = DarkInfo,
    infoBg = DarkInfoBg,
    codeBg = DarkCodeBg,
    gutterBg = DarkGutterBg,
    surface2 = DarkSurface2,
    surface3 = DarkSurface3,
    border = DarkBorder,
    textMuted = DarkTextMuted,
    textSoft = DarkTextSoft,
    tokKeyword = Color(0xFFC792EA),
    tokString = Color(0xFFC3E88D),
    tokNumber = Color(0xFFF78C6C),
    tokComment = Color(0xFF677087),
    tokTag = Color(0xFFFF757F),
    tokAttr = Color(0xFFFFCB6B),
    tokVar = Color(0xFF89DDFF),
  )

private val LightIdeColors =
  IdeExtendedColors(
    success = LightSuccess,
    successBg = LightSuccessBg,
    warning = LightWarning,
    warningBg = LightWarningBg,
    danger = LightDanger,
    dangerBg = LightDangerBg,
    info = LightInfo,
    infoBg = LightInfoBg,
    codeBg = LightCodeBg,
    gutterBg = LightGutterBg,
    surface2 = LightSurface2,
    surface3 = LightSurface3,
    border = LightBorder,
    textMuted = LightTextMuted,
    textSoft = LightTextSoft,
    tokKeyword = Color(0xFF7C3AED),
    tokString = Color(0xFF15803D),
    tokNumber = Color(0xFFC2410C),
    tokComment = Color(0xFF7E889E),
    tokTag = Color(0xFFBE123C),
    tokAttr = Color(0xFFA16207),
    tokVar = Color(0xFF0369A1),
  )

val LocalIdeColors = staticCompositionLocalOf { DarkIdeColors }

private val DarkColorScheme =
  darkColorScheme(
    primary = DarkPrimary,
    onPrimary = DarkOnPrimary,
    primaryContainer = DarkPrimaryContainer,
    onPrimaryContainer = DarkOnPrimaryContainer,
    secondary = DarkSecondary,
    onSecondary = DarkOnSecondary,
    tertiary = DarkTertiary,
    background = DarkBg,
    onBackground = DarkText,
    surface = DarkSurface,
    onSurface = DarkText,
    surfaceVariant = DarkSurface2,
    onSurfaceVariant = DarkTextMuted,
    outline = DarkBorder,
    error = DarkDanger,
  )

private val LightColorScheme =
  lightColorScheme(
    primary = LightPrimary,
    onPrimary = LightOnPrimary,
    primaryContainer = LightPrimaryContainer,
    onPrimaryContainer = LightOnPrimaryContainer,
    secondary = LightSecondary,
    onSecondary = LightOnSecondary,
    tertiary = LightTertiary,
    background = LightBg,
    onBackground = LightText,
    surface = LightSurface,
    onSurface = LightText,
    surfaceVariant = LightSurface2,
    onSurfaceVariant = LightTextMuted,
    outline = LightBorder,
    error = LightDanger,
  )

val DroidXamppShapes =
  Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
  )

@Composable
fun DroidXamppTheme(
  darkTheme: Boolean = true,
  content: @Composable () -> Unit,
) {
  val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
  val ideColors = if (darkTheme) DarkIdeColors else LightIdeColors

  CompositionLocalProvider(LocalIdeColors provides ideColors) {
    MaterialTheme(
      colorScheme = colorScheme,
      typography = Typography,
      shapes = DroidXamppShapes,
      content = content,
    )
  }
}

object DroidXamppColors {
  val current: IdeExtendedColors
    @Composable get() = LocalIdeColors.current
}
