package com.fabrice.armoire

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// Accent « vert médical » sobre, décliné clair / sombre.
private val Vert = Color(0xFF0F766E)
private val VertClair = Color(0xFF5EEAD4)

private val CouleursClaires = lightColorScheme(
    primary = Vert,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFCCFBF1),
    onPrimaryContainer = Color(0xFF042F2E),
    secondary = Color(0xFF4B635F),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFCDE8E3),
    onSecondaryContainer = Color(0xFF0B1F1D),
    tertiary = Color(0xFF7C5800),
    background = Color(0xFFFFFBFF),
    onBackground = Color(0xFF191C1B),
    surface = Color(0xFFFFFBFF),
    onSurface = Color(0xFF191C1B),
    surfaceVariant = Color(0xFFDBE4E2),
    onSurfaceVariant = Color(0xFF3F4947),
    outline = Color(0xFF6F7977),
    outlineVariant = Color(0xFFBEC9C6),
    error = Color(0xFFBA1A1A),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
)

private val CouleursSombres = darkColorScheme(
    primary = VertClair,
    onPrimary = Color(0xFF003731),
    primaryContainer = Color(0xFF115E59),
    onPrimaryContainer = Color(0xFFCCFBF1),
    secondary = Color(0xFFB1CCC7),
    onSecondary = Color(0xFF1D3531),
    secondaryContainer = Color(0xFF334B48),
    onSecondaryContainer = Color(0xFFCDE8E3),
    tertiary = Color(0xFFF3BF48),
    background = Color(0xFF101413),
    onBackground = Color(0xFFE0E3E1),
    surface = Color(0xFF101413),
    onSurface = Color(0xFFE0E3E1),
    surfaceVariant = Color(0xFF3F4947),
    onSurfaceVariant = Color(0xFFBEC9C6),
    outline = Color(0xFF899390),
    outlineVariant = Color(0xFF3F4947),
    error = Color(0xFFFFB4AB),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
)

private val Typographie = Typography(
    headlineMedium = TextStyle(fontSize = 27.sp, lineHeight = 34.sp, fontWeight = FontWeight.SemiBold),
    headlineSmall = TextStyle(fontSize = 23.sp, lineHeight = 30.sp, fontWeight = FontWeight.SemiBold),
    titleLarge = TextStyle(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 21.sp),
    labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
)

@Composable
fun ArmoireTheme(
    sombre: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (sombre) CouleursSombres else CouleursClaires,
        typography = Typographie,
        content = content,
    )
}

// Couleurs sémantiques (badges d'ordonnance / péremption), lisibles dans les deux thèmes.
object Semantique {
    val VertFond = Color(0xFFDCFCE7)
    val VertTexte = Color(0xFF166534)
    val OrangeFond = Color(0xFFFFEDD5)
    val OrangeTexte = Color(0xFF9A3412)
    val RougeFond = Color(0xFFFEE2E2)
    val RougeTexte = Color(0xFF991B1B)
    val BleuFond = Color(0xFFE0F2FE)
    val BleuTexte = Color(0xFF075985)
}
