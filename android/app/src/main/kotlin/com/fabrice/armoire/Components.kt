package com.fabrice.armoire

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp

/** Petit badge coloré (ordonnance, armoire…). */
@Composable
fun Badge(
    texte: String,
    fond: Color,
    contenu: Color,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .background(fond, RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(
            texte,
            style = MaterialTheme.typography.labelLarge,
            color = contenu,
            maxLines = 1,
        )
    }
}

@Composable
fun BadgeOrdonnance(sansOrdonnance: Boolean) {
    if (sansOrdonnance) {
        Badge("Sans ordonnance", Semantique.VertFond, Semantique.VertTexte)
    } else {
        Badge("Sur ordonnance", Semantique.OrangeFond, Semantique.OrangeTexte)
    }
}

@Composable
fun BadgeArmoire(modifier: Modifier = Modifier) {
    Badge("dans mon armoire", Semantique.VertFond, Semantique.VertTexte, modifier)
}

/** Écran vide explicite : icône, titre, explication, action facultative. */
@Composable
fun EmptyState(
    icone: ImageVector,
    titre: String,
    message: String,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 32.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            icone,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(56.dp),
        )
        Spacer(Modifier.height(16.dp))
        Text(
            titre,
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        if (action != null) {
            Spacer(Modifier.height(20.dp))
            action()
        }
    }
}

@Composable
fun ErrorPanel(
    message: String,
    onRetry: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            message,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.error,
            textAlign = TextAlign.Center,
        )
        if (onRetry != null) {
            Spacer(Modifier.height(16.dp))
            OutlinedButton(onClick = onRetry) {
                Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Réessayer")
            }
        }
    }
}

@Composable
fun LoadingBox(message: String = "Chargement…", modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        CircularProgressIndicator()
        Spacer(Modifier.height(16.dp))
        Text(
            message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
fun SectionTitre(texte: String) {
    Text(
        texte,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 20.dp, bottom = 6.dp),
    )
}

/** « 2027-03 » → « 03/2027 » (ou « date inconnue »). */
fun formaterPeremption(p: String?): String {
    if (p.isNullOrBlank()) return "date inconnue"
    val morceaux = p.split("-")
    if (morceaux.size < 2) return p
    val an = morceaux[0]
    val mois = morceaux[1].padStart(2, '0')
    return "$mois/$an"
}

fun libelleStatut(statut: String): String = when (statut) {
    "perime" -> "Périmé"
    "bientot" -> "Expire bientôt"
    "ok" -> "Valide"
    else -> "Date inconnue"
}

/** Met en gras les passages encadrés par << >> dans l'extrait renvoyé par l'API. */
@Composable
fun extraitAnnote(extrait: String?): AnnotatedString {
    if (extrait.isNullOrBlank()) return buildAnnotatedString { append("") }
    val gras = SpanStyle(
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
    )
    return buildAnnotatedString {
        var i = 0
        while (i < extrait.length) {
            val debut = extrait.indexOf("<<", i)
            if (debut < 0) {
                append(extrait.substring(i))
                break
            }
            append(extrait.substring(i, debut))
            val fin = extrait.indexOf(">>", debut + 2)
            if (fin < 0) {
                append(extrait.substring(debut + 2))
                break
            }
            withStyle(gras) { append(extrait.substring(debut + 2, fin)) }
            i = fin + 2
        }
    }
}

/**
 * Couleur du stock restant : discret quand il est confortable, orange sous le
 * seuil d'alerte, rouge quand la boîte est vide.
 */
@Composable
fun couleurStock(restants: Int?): Color = when {
    restants == null -> MaterialTheme.colorScheme.onSurfaceVariant
    Comprimes.estVide(restants) -> Semantique.RougeTexte
    Comprimes.estFaible(restants) -> Semantique.OrangeTexte
    else -> MaterialTheme.colorScheme.onSurfaceVariant
}
