package io.indusy55.pnixgene.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.indusy55.pnixgene.ui.theme.EyebrowStyle
import io.indusy55.pnixgene.ui.theme.MonoSmallStyle
import io.indusy55.pnixgene.ui.theme.MonoStyle
import io.indusy55.pnixgene.ui.theme.PnixColors
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

/** Filled Material 3 card with the Pnixgene content padding convention. */
@Composable
fun PnixCard(
  modifier: Modifier = Modifier,
  onClick: (() -> Unit)? = null,
  contentPadding: PaddingValues = PaddingValues(16.dp),
  borderColor: Color = Color.Transparent,
  background: Color = MaterialTheme.colorScheme.surfaceContainerLow,
  content: @Composable ColumnScope.() -> Unit,
) {
  val colors =
    CardDefaults.cardColors(
      containerColor = background,
      contentColor = MaterialTheme.colorScheme.onSurface,
    )
  val border = if (borderColor != Color.Transparent) BorderStroke(1.dp, borderColor) else null
  val shape = MaterialTheme.shapes.large
  if (onClick != null) {
    Card(
      onClick = onClick,
      modifier = modifier,
      shape = shape,
      colors = colors,
      border = border,
    ) {
      Column(modifier = Modifier.padding(contentPadding), content = content)
    }
  } else {
    Card(
      modifier = modifier,
      shape = shape,
      colors = colors,
      border = border,
    ) {
      Column(modifier = Modifier.padding(contentPadding), content = content)
    }
  }
}

@Composable
fun Eyebrow(
  text: String,
  modifier: Modifier = Modifier,
  color: Color = MaterialTheme.colorScheme.primary,
) {
  Text(
    text = text,
    modifier = modifier,
    style = EyebrowStyle,
    color = color,
    maxLines = 2,
    overflow = TextOverflow.Ellipsis,
  )
}

@Composable
fun ScreenHeader(
  title: String,
  subtitle: String,
  modifier: Modifier = Modifier,
  trailing: (@Composable () -> Unit)? = null,
) {
  Row(
    modifier = modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Column(modifier = Modifier.weight(1f)) {
      Text(
        text = title,
        style = MaterialTheme.typography.headlineMedium,
        color = MaterialTheme.colorScheme.onSurface,
      )
      Spacer(Modifier.height(4.dp))
      Text(
        text = subtitle,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
    if (trailing != null) {
      Spacer(Modifier.width(12.dp))
      trailing()
    }
  }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, trailing: (@Composable () -> Unit)? = null) {
  Row(
    modifier = modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Text(
      text = text,
      style = MaterialTheme.typography.titleMedium,
      color = MaterialTheme.colorScheme.onSurface,
      modifier = Modifier.weight(1f),
    )
    if (trailing != null) trailing()
  }
}

@Composable
fun StatusPill(
  text: String,
  color: Color,
  modifier: Modifier = Modifier,
  icon: ImageVector? = null,
) {
  Surface(
    modifier = modifier,
    shape = MaterialTheme.shapes.small,
    color = color.copy(alpha = 0.14f),
    contentColor = color,
    border = BorderStroke(1.dp, color.copy(alpha = 0.24f)),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
      if (icon != null) {
        Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(14.dp), tint = color)
      }
      Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = color,
        fontWeight = FontWeight.Medium,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}

/** Material 3 filled button. */
@Composable
fun PrimaryButton(
  text: String,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  enabled: Boolean = true,
  icon: ImageVector? = null,
  container: Color = MaterialTheme.colorScheme.primary,
  contentColor: Color = MaterialTheme.colorScheme.onPrimary,
) {
  Button(
    onClick = onClick,
    modifier = modifier.heightIn(min = 48.dp),
    enabled = enabled,
    colors = ButtonDefaults.buttonColors(containerColor = container, contentColor = contentColor),
  ) {
    if (icon != null) {
      Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(18.dp))
      Spacer(Modifier.width(8.dp))
    }
    Text(text = text, style = MaterialTheme.typography.labelLarge, maxLines = 1)
  }
}

/** Material 3 outlined button for secondary actions. */
@Composable
fun SecondaryButton(
  text: String,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  enabled: Boolean = true,
  icon: ImageVector? = null,
  contentColor: Color = MaterialTheme.colorScheme.primary,
) {
  OutlinedButton(
    onClick = onClick,
    modifier = modifier.heightIn(min = 48.dp),
    enabled = enabled,
    colors = ButtonDefaults.outlinedButtonColors(contentColor = contentColor),
  ) {
    if (icon != null) {
      Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(18.dp))
      Spacer(Modifier.width(8.dp))
    }
    Text(text = text, style = MaterialTheme.typography.labelLarge, maxLines = 1)
  }
}

/** Material 3 filled tonal icon button. */
@Composable
fun RoundIconButton(
  icon: ImageVector,
  contentDescription: String,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
  enabled: Boolean = true,
  background: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
) {
  FilledTonalIconButton(
    onClick = onClick,
    modifier = modifier.size(40.dp),
    enabled = enabled,
    colors =
      IconButtonDefaults.filledTonalIconButtonColors(
        containerColor = background,
        contentColor = tint,
      ),
  ) {
    Icon(
      imageVector = icon,
      contentDescription = contentDescription,
      modifier = Modifier.size(22.dp),
    )
  }
}

/** Material 3 filter chip used for filters, quick actions and selection groups. */
@Composable
fun PnixPillButton(
  text: String,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  selected: Boolean = false,
  icon: ImageVector? = null,
  enabled: Boolean = true,
) {
  val leading = icon ?: if (selected) PnixIcons.Check else null
  FilterChip(
    selected = selected,
    onClick = onClick,
    modifier = modifier,
    enabled = enabled,
    label = { Text(text = text, style = MaterialTheme.typography.labelLarge, maxLines = 1) },
    leadingIcon =
      leading?.let { vector ->
        {
          Icon(
            imageVector = vector,
            contentDescription = null,
            modifier = Modifier.size(FilterChipDefaults.IconSize),
          )
        }
      },
  )
}

@Composable
fun MonogramBadge(
  name: String,
  seed: String,
  modifier: Modifier = Modifier,
  size: Dp = 52.dp,
  accentOverride: Color? = null,
) {
  val color = accentOverride ?: monogramColor(seed)
  val glyph = name.trim().take(2).ifEmpty { "P" }
  Box(
    modifier =
      modifier
        .size(size)
        .clip(RoundedCornerShape(size * 0.28f))
        .background(color.copy(alpha = 0.16f))
        .border(1.dp, color.copy(alpha = 0.32f), RoundedCornerShape(size * 0.28f)),
    contentAlignment = Alignment.Center,
  ) {
    Text(
      text = glyph,
      style = MaterialTheme.typography.titleMedium.copy(fontSize = (size.value * 0.32f).sp),
      color = color,
      fontWeight = FontWeight.SemiBold,
      maxLines = 1,
    )
  }
}

@Composable
fun monogramColor(seed: String): Color {
  val scheme = MaterialTheme.colorScheme
  val palette = listOf(scheme.primary, scheme.secondary, scheme.tertiary)
  return palette[abs(seed.hashCode()) % palette.size]
}

@Composable
fun PnixLinearProgress(
  progress: Float?,
  modifier: Modifier = Modifier,
  color: Color = MaterialTheme.colorScheme.primary,
) {
  val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
  if (progress == null) {
    val transition = rememberInfiniteTransition(label = "indeterminate-progress")
    val fraction by
      transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(animation = tween(1200, easing = LinearEasing), repeatMode = RepeatMode.Restart),
        label = "indeterminate-fraction",
      )
    Canvas(modifier = modifier.height(8.dp).fillMaxWidth()) {
      val radius = CornerRadius(size.height / 2f, size.height / 2f)
      drawRoundRect(color = trackColor, cornerRadius = radius)
      val segment = size.width * 0.34f
      val start = (size.width + segment) * fraction - segment
      val clampedStart = start.coerceAtLeast(-segment * 0.5f)
      val visibleStart = clampedStart.coerceAtLeast(0f)
      val visibleEnd = (clampedStart + segment).coerceAtMost(size.width)
      if (visibleEnd > visibleStart) {
        drawRoundRect(
          color = color,
          topLeft = Offset(visibleStart, 0f),
          size = Size(visibleEnd - visibleStart, size.height),
          cornerRadius = radius,
        )
      }
    }
  } else {
    val clamped = progress.coerceIn(0f, 1f)
    Canvas(modifier = modifier.height(8.dp).fillMaxWidth()) {
      val radius = CornerRadius(size.height / 2f, size.height / 2f)
      drawRoundRect(color = trackColor, cornerRadius = radius)
      if (clamped > 0f) {
        drawRoundRect(
          color = color,
          size = Size(size.width * clamped, size.height),
          cornerRadius = radius,
        )
      }
    }
  }
}

@Composable
fun PnixDivider(modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.outlineVariant) {
  HorizontalDivider(modifier = modifier, thickness = 1.dp, color = color)
}

@Composable
fun InfoRow(
  label: String,
  value: String,
  modifier: Modifier = Modifier,
  mono: Boolean = false,
  valueColor: Color = MaterialTheme.colorScheme.onSurface,
) {
  Row(
    modifier = modifier.fillMaxWidth().padding(vertical = 6.dp),
    horizontalArrangement = Arrangement.spacedBy(16.dp),
    verticalAlignment = Alignment.Top,
  ) {
    Text(
      text = label,
      style = MaterialTheme.typography.bodySmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
      modifier = Modifier.weight(0.42f),
    )
    Text(
      text = value,
      style = if (mono) MonoSmallStyle else MaterialTheme.typography.bodySmall,
      color = valueColor,
      modifier = Modifier.weight(0.58f),
      textAlign = TextAlign.End,
    )
  }
}

@Composable
fun EmptyStateCard(
  icon: ImageVector,
  title: String,
  body: String,
  modifier: Modifier = Modifier,
  actionText: String? = null,
  onAction: (() -> Unit)? = null,
) {
  PnixCard(modifier = modifier.fillMaxWidth(), contentPadding = PaddingValues(20.dp)) {
    Box(
      modifier =
        Modifier
          .size(48.dp)
          .clip(MaterialTheme.shapes.medium)
          .background(MaterialTheme.colorScheme.primaryContainer),
      contentAlignment = Alignment.Center,
    ) {
      Icon(
        imageVector = icon,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onPrimaryContainer,
        modifier = Modifier.size(24.dp),
      )
    }
    Spacer(Modifier.height(14.dp))
    Text(text = title, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
    if (body.isNotBlank()) {
      Spacer(Modifier.height(6.dp))
      Text(text = body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (actionText != null && onAction != null) {
      Spacer(Modifier.height(16.dp))
      PrimaryButton(text = actionText, onClick = onAction, icon = PnixIcons.ChevronRight)
    }
  }
}

@Composable
fun ErrorNotice(
  title: String,
  body: String,
  modifier: Modifier = Modifier,
  actionText: String? = null,
  onAction: (() -> Unit)? = null,
  icon: ImageVector = PnixIcons.Warning,
) {
  Surface(
    modifier = modifier.fillMaxWidth(),
    shape = MaterialTheme.shapes.large,
    color = MaterialTheme.colorScheme.errorContainer,
    contentColor = MaterialTheme.colorScheme.onErrorContainer,
  ) {
    Column(modifier = Modifier.padding(16.dp)) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
          imageVector = icon,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.onErrorContainer,
          modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(10.dp))
        Text(
          text = title,
          style = MaterialTheme.typography.titleSmall,
          color = MaterialTheme.colorScheme.onErrorContainer,
        )
      }
      if (body.isNotBlank()) {
        Spacer(Modifier.height(6.dp))
        Text(
          text = body,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onErrorContainer,
        )
      }
      if (actionText != null && onAction != null) {
        Spacer(Modifier.height(12.dp))
        SecondaryButton(
          text = actionText,
          onClick = onAction,
          contentColor = MaterialTheme.colorScheme.onErrorContainer,
        )
      }
    }
  }
}

@Composable
fun HeroSurface(
  modifier: Modifier = Modifier,
  content: @Composable BoxScope.() -> Unit,
) {
  Box(
    modifier =
      modifier
        .fillMaxWidth()
        .clip(MaterialTheme.shapes.extraLarge)
        .background(
          Brush.linearGradient(
            colors =
              listOf(
                PnixColors.HeroTop,
                PnixColors.HeroBottom,
                MaterialTheme.colorScheme.surfaceContainerLow,
              ),
          ),
        ),
    content = content,
  )
}

@Composable
fun rememberFormattedBytes(bytes: Long): String {
  val context = LocalContext.current
  val configuration = LocalConfiguration.current
  val locale = context.resources.configuration.locales[0]
  return remember(bytes, configuration, locale) { formatBytes(bytes, locale) }
}

fun formatBytes(bytes: Long, locale: Locale = Locale.getDefault()): String {
  val units = arrayOf("B", "KB", "MB", "GB", "TB")
  var value = bytes.coerceAtLeast(0L).toDouble()
  var unitIndex = 0
  while (value >= 1024.0 && unitIndex < units.lastIndex) {
    value /= 1024.0
    unitIndex++
  }
  val format = NumberFormat.getNumberInstance(locale)
  format.maximumFractionDigits = if (unitIndex == 0) 0 else 1
  return "${format.format(value)} ${units[unitIndex]}"
}

@Composable
fun rememberFormattedDate(epochMillis: Long): String {
  val context = LocalContext.current
  val locale = context.resources.configuration.locales[0]
  return remember(epochMillis, locale) { formatDate(epochMillis, locale) }
}

fun formatDate(epochMillis: Long, locale: Locale = Locale.getDefault()): String =
  DateFormat.getDateInstance(DateFormat.MEDIUM, locale).format(Date(epochMillis))

@Composable
fun rememberFormattedNumber(value: Number): String {
  val context = LocalContext.current
  val locale = context.resources.configuration.locales[0]
  return remember(value, locale) { NumberFormat.getIntegerInstance(locale).format(value) }
}

@Composable
fun MonoLabel(
  text: String,
  modifier: Modifier = Modifier,
  color: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
  Text(text = text, modifier = modifier, style = MonoSmallStyle, color = color)
}

@Composable
fun MonoBody(
  text: String,
  modifier: Modifier = Modifier,
  color: Color = MaterialTheme.colorScheme.onSurface,
) {
  Text(text = text, modifier = modifier, style = MonoStyle, color = color)
}
