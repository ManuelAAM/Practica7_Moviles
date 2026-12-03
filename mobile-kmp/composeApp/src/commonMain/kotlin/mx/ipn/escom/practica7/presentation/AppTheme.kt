package mx.ipn.escom.practica7.presentation

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import mx.ipn.escom.practica7.domain.DarkModePreference
import mx.ipn.escom.practica7.domain.InstitutionalTheme

// Tema Guinda IPN (WCAG AA contrast compliant palettes)
private val IpnLightColors = lightColorScheme(
    primary = Color(0xFF6C1D45),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFFFD8E7),
    onPrimaryContainer = Color(0xFF3E0022),
    secondary = Color(0xFF7B4E62),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFFFD8E7),
    onSecondaryContainer = Color(0xFF2F0D1E),
    tertiary = Color(0xFF8B5000),
    onTertiary = Color(0xFFFFFFFF),
    background = Color(0xFFFFFBFF),
    onBackground = Color(0xFF201A1C),
    surface = Color(0xFFFFFBFF),
    onSurface = Color(0xFF201A1C),
    surfaceVariant = Color(0xFFF3DDE4),
    onSurfaceVariant = Color(0xFF514348),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
)

private val IpnDarkColors = darkColorScheme(
    primary = Color(0xFFFFB0D0),
    onPrimary = Color(0xFF5A0B33),
    primaryContainer = Color(0xFF6C1D45),
    onPrimaryContainer = Color(0xFFFFD8E7),
    secondary = Color(0xFFE5BDCB),
    onSecondary = Color(0xFF432934),
    secondaryContainer = Color(0xFF5B3F4B),
    onSecondaryContainer = Color(0xFFFFD8E7),
    tertiary = Color(0xFFFFB86B),
    onTertiary = Color(0xFF4A2800),
    background = Color(0xFF1A1114),
    onBackground = Color(0xFFECE0E3),
    surface = Color(0xFF1A1114),
    onSurface = Color(0xFFECE0E3),
    surfaceVariant = Color(0xFF514348),
    onSurfaceVariant = Color(0xFFD5C2C8),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
)

// Tema Azul ESCOM (WCAG AA contrast compliant palettes)
private val EscomLightColors = lightColorScheme(
    primary = Color(0xFF003B73),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD4E3FF),
    onPrimaryContainer = Color(0xFF001C3A),
    secondary = Color(0xFF0059B3),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFD8E7FF),
    onSecondaryContainer = Color(0xFF001D3D),
    tertiary = Color(0xFF006970),
    onTertiary = Color(0xFFFFFFFF),
    background = Color(0xFFFDFCFF),
    onBackground = Color(0xFF1A1C1E),
    surface = Color(0xFFFDFCFF),
    onSurface = Color(0xFF1A1C1E),
    surfaceVariant = Color(0xFFDFE2EB),
    onSurfaceVariant = Color(0xFF43474E),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
)

private val EscomDarkColors = darkColorScheme(
    primary = Color(0xFFA5C8FF),
    onPrimary = Color(0xFF00315F),
    primaryContainer = Color(0xFF003B73),
    onPrimaryContainer = Color(0xFFD4E3FF),
    secondary = Color(0xFFAAC7FF),
    onSecondary = Color(0xFF002F65),
    secondaryContainer = Color(0xFF00458E),
    onSecondaryContainer = Color(0xFFD8E7FF),
    tertiary = Color(0xFF4DD9E4),
    onTertiary = Color(0xFF00363A),
    background = Color(0xFF111318),
    onBackground = Color(0xFFE2E2E9),
    surface = Color(0xFF111318),
    onSurface = Color(0xFFE2E2E9),
    surfaceVariant = Color(0xFF43474E),
    onSurfaceVariant = Color(0xFFC3C6CF),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
)

@Composable
fun Practica7InstitutionalTheme(
    institutionalTheme: InstitutionalTheme,
    darkModePreference: DarkModePreference,
    content: @Composable () -> Unit,
) {
    val isDark = when (darkModePreference) {
        DarkModePreference.SYSTEM -> isSystemInDarkTheme()
        DarkModePreference.LIGHT -> false
        DarkModePreference.DARK -> true
    }

    val colorScheme = when (institutionalTheme) {
        InstitutionalTheme.IPN_GUINDA -> if (isDark) IpnDarkColors else IpnLightColors
        InstitutionalTheme.ESCOM_AZUL -> if (isDark) EscomDarkColors else EscomLightColors
    }

    MaterialTheme(
        colorScheme = colorScheme,
        content = content,
    )
}
