// Modified in worstpossibleuserlol/OfflineLLM; derived from https://github.com/jegly/OfflineLLM under Apache-2.0.
package com.worstpossibleuserlol.offlinellm.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.font.FontFamily

// The fork deliberately ships no third-party font binaries. Use the device system font.
enum class AppFont(val key: String, val displayName: String, val family: FontFamily) {
    SYSTEM_DEFAULT("system", "System Default", FontFamily.Default),
}

fun appFontFromKey(key: String): AppFont = AppFont.SYSTEM_DEFAULT

private val baseline = Typography()

fun buildAppTypography(fontFamily: FontFamily, scale: Float = 1f): Typography =
    Typography(
        displayLarge = baseline.displayLarge.copy(fontFamily = fontFamily, fontSize = baseline.displayLarge.fontSize * scale, lineHeight = baseline.displayLarge.lineHeight * scale),
        displayMedium = baseline.displayMedium.copy(fontFamily = fontFamily, fontSize = baseline.displayMedium.fontSize * scale, lineHeight = baseline.displayMedium.lineHeight * scale),
        displaySmall = baseline.displaySmall.copy(fontFamily = fontFamily, fontSize = baseline.displaySmall.fontSize * scale, lineHeight = baseline.displaySmall.lineHeight * scale),
        headlineLarge = baseline.headlineLarge.copy(fontFamily = fontFamily, fontSize = baseline.headlineLarge.fontSize * scale, lineHeight = baseline.headlineLarge.lineHeight * scale),
        headlineMedium = baseline.headlineMedium.copy(fontFamily = fontFamily, fontSize = baseline.headlineMedium.fontSize * scale, lineHeight = baseline.headlineMedium.lineHeight * scale),
        headlineSmall = baseline.headlineSmall.copy(fontFamily = fontFamily, fontSize = baseline.headlineSmall.fontSize * scale, lineHeight = baseline.headlineSmall.lineHeight * scale),
        titleLarge = baseline.titleLarge.copy(fontFamily = fontFamily, fontSize = baseline.titleLarge.fontSize * scale, lineHeight = baseline.titleLarge.lineHeight * scale),
        titleMedium = baseline.titleMedium.copy(fontFamily = fontFamily, fontSize = baseline.titleMedium.fontSize * scale, lineHeight = baseline.titleMedium.lineHeight * scale),
        titleSmall = baseline.titleSmall.copy(fontFamily = fontFamily, fontSize = baseline.titleSmall.fontSize * scale, lineHeight = baseline.titleSmall.lineHeight * scale),
        bodyLarge = baseline.bodyLarge.copy(fontFamily = fontFamily, fontSize = baseline.bodyLarge.fontSize * scale, lineHeight = baseline.bodyLarge.lineHeight * scale),
        bodyMedium = baseline.bodyMedium.copy(fontFamily = fontFamily, fontSize = baseline.bodyMedium.fontSize * scale, lineHeight = baseline.bodyMedium.lineHeight * scale),
        bodySmall = baseline.bodySmall.copy(fontFamily = fontFamily, fontSize = baseline.bodySmall.fontSize * scale, lineHeight = baseline.bodySmall.lineHeight * scale),
        labelLarge = baseline.labelLarge.copy(fontFamily = fontFamily, fontSize = baseline.labelLarge.fontSize * scale, lineHeight = baseline.labelLarge.lineHeight * scale),
        labelMedium = baseline.labelMedium.copy(fontFamily = fontFamily, fontSize = baseline.labelMedium.fontSize * scale, lineHeight = baseline.labelMedium.lineHeight * scale),
        labelSmall = baseline.labelSmall.copy(fontFamily = fontFamily, fontSize = baseline.labelSmall.fontSize * scale, lineHeight = baseline.labelSmall.lineHeight * scale),
    )
