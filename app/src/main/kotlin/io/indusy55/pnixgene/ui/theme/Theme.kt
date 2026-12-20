package io.indusy55.pnixgene.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** Brand palette for Pnixgene's obsidian developer-console look. */
object PnixColors {
  val Ink = Color(0xFF070C11)
  val InkSoft = Color(0xFF0A1218)
  val Surface = Color(0xFF0F1921)
  val SurfaceRaised = Color(0xFF14222D)
  val SurfaceHigh = Color(0xFF1A2C39)
  val Outline = Color(0xFF273D4C)
  val OutlineSoft = Color(0xFF1A2A36)
  val Mint = Color(0xFF5EF2B0)
  val MintDeep = Color(0xFF103A2C)
  val Cyan = Color(0xFF78C8FF)
  val CyanDeep = Color(0xFF123347)
  val Amber = Color(0xFFFFC078)
  val AmberDeep = Color(0xFF3E2B13)
  val Coral = Color(0xFFFF7F8E)
  val CoralDeep = Color(0xFF43151E)
  val Debian = Color(0xFFE8457A)
  val Text = Color(0xFFEAF3F8)
  val Muted = Color(0xFF92AAB9)
  val Faint = Color(0xFF60798A)
  val HeroTop = Color(0xFF0C2627)
  val HeroBottom = Color(0xFF0E1B26)
}

private val PnixDarkScheme =
  darkColorScheme(
    primary = PnixColors.Mint,
    onPrimary = Color(0xFF032015),
    primaryContainer = PnixColors.MintDeep,
    onPrimaryContainer = Color(0xFFC6FFE7),
    secondary = PnixColors.Cyan,
    onSecondary = Color(0xFF062334),
    secondaryContainer = PnixColors.CyanDeep,
    onSecondaryContainer = Color(0xFFD4ECFF),
    tertiary = PnixColors.Amber,
    onTertiary = Color(0xFF3D2600),
    tertiaryContainer = PnixColors.AmberDeep,
    onTertiaryContainer = Color(0xFFFFE0BA),
    background = PnixColors.Ink,
    onBackground = PnixColors.Text,
    surface = PnixColors.Surface,
    onSurface = PnixColors.Text,
    surfaceVariant = PnixColors.SurfaceRaised,
    onSurfaceVariant = PnixColors.Muted,
    outline = PnixColors.Outline,
    outlineVariant = PnixColors.OutlineSoft,
    error = PnixColors.Coral,
    onError = Color(0xFF45000A),
    errorContainer = PnixColors.CoralDeep,
    onErrorContainer = Color(0xFFFFD9DE),
    surfaceContainerLowest = PnixColors.Ink,
    surfaceContainerLow = PnixColors.InkSoft,
    surfaceContainer = PnixColors.Surface,
    surfaceContainerHigh = PnixColors.SurfaceRaised,
    surfaceContainerHighest = PnixColors.SurfaceHigh,
    inverseSurface = PnixColors.Text,
    inverseOnSurface = PnixColors.Ink,
    scrim = Color.Black,
  )

private val PnixTypography =
  Typography(
    displaySmall =
      TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 34.sp,
        lineHeight = 40.sp,
        letterSpacing = (-0.6).sp,
      ),
    headlineMedium =
      TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 26.sp,
        lineHeight = 32.sp,
        letterSpacing = (-0.3).sp,
      ),
    headlineSmall =
      TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        letterSpacing = (-0.2).sp,
      ),
    titleLarge =
      TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
      ),
    titleMedium =
      TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
      ),
    titleSmall =
      TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp,
      ),
    bodyLarge =
      TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 23.sp,
      ),
    bodyMedium =
      TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 21.sp,
      ),
    bodySmall =
      TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 18.sp,
      ),
    labelLarge =
      TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        letterSpacing = 0.2.sp,
      ),
    labelMedium =
      TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.3.sp,
      ),
    labelSmall =
      TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.5.sp,
      ),
  )

val EyebrowStyle =
  TextStyle(
    fontFamily = FontFamily.SansSerif,
    fontWeight = FontWeight.SemiBold,
    fontSize = 11.sp,
    lineHeight = 14.sp,
    letterSpacing = 1.5.sp,
  )

val MonoStyle =
  TextStyle(
    fontFamily = FontFamily.Monospace,
    fontWeight = FontWeight.Normal,
    fontSize = 13.sp,
    lineHeight = 20.sp,
  )

val MonoSmallStyle =
  TextStyle(
    fontFamily = FontFamily.Monospace,
    fontWeight = FontWeight.Normal,
    fontSize = 11.5.sp,
    lineHeight = 17.sp,
  )

@Composable
fun PnixgeneTheme(content: @Composable () -> Unit) {
  MaterialTheme(
    colorScheme = PnixDarkScheme,
    typography = PnixTypography,
    content = content,
  )
}
