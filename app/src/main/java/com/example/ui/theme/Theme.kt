package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

val StanColorScheme = darkColorScheme(
  primary = StanRed,
  onPrimary = StanTextPrimary,
  primaryContainer = StanRedContainer,
  onPrimaryContainer = StanRedLight,
  secondary = StanRedLight,
  onSecondary = StanBlack,
  secondaryContainer = StanSurfaceHighlight,
  onSecondaryContainer = StanTextPrimary,
  tertiary = StanRed,
  onTertiary = StanTextPrimary,
  background = StanBackground,
  onBackground = StanTextPrimary,
  surface = StanSurface,
  onSurface = StanTextPrimary,
  surfaceVariant = StanSurfaceVariant,
  onSurfaceVariant = StanTextSecondary,
  outline = StanBorder,
  outlineVariant = StanSurfaceHighlight,
  error = StanRed,
  onError = StanTextPrimary
)

@Composable
fun StanTheme(
  content: @Composable () -> Unit
) {
  MaterialTheme(
    colorScheme = StanColorScheme,
    typography = Typography,
    content = content
  )
}

@Composable
fun MyApplicationTheme(
  darkTheme: Boolean = true,
  dynamicColor: Boolean = false,
  content: @Composable () -> Unit
) {
  StanTheme(content = content)
}

