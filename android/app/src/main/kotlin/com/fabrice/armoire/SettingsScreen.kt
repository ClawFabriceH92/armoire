package com.fabrice.armoire

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** Écran 5 — informations, source des données et mises à jour. */
@Composable
fun SettingsScreen(store: LocalStore) {
    var verifEnCours by remember { mutableStateOf(false) }
    var baseLe by remember { mutableStateOf<String?>(null) }
    var baseDispo by remember { mutableStateOf<MajBase.Info?>(null) }
    var majBaseEnCours by remember { mutableStateOf(false) }
    var baseMessage by remember { mutableStateOf<String?>(null) }
    var verifMessage by remember { mutableStateOf<String?>(null) }
    var update by remember { mutableStateOf<UpdateChecker.UpdateInfo?>(null) }
    var installationEnCours by remember { mutableStateOf(false) }

    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    androidx.compose.runtime.LaunchedEffect(Unit) {
        baseLe = store.baseLe()
        baseDispo = MajBase.disponible()
    }

    fun ouvrirLien(url: String) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(context, "Aucun navigateur trouvé.", Toast.LENGTH_SHORT).show()
        }
    }

    fun verifierMiseAJour() {
        verifEnCours = true
        verifMessage = null
        update = null
        scope.launch {
            try {
                val info = UpdateChecker.fetch()
                when {
                    info == null -> verifMessage = "Aucune release publiée pour le moment."
                    !info.isNewer -> verifMessage =
                        "Tu utilises déjà la dernière version (${BuildConfig.VERSION_NAME})."
                    else -> {
                        update = info
                        verifMessage = "Version ${info.tag} disponible."
                    }
                }
            } catch (e: Exception) {
                verifMessage = "Vérification impossible : ${e.message ?: "réseau indisponible"}"
            } finally {
                verifEnCours = false
            }
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(top = 12.dp, bottom = 32.dp),
    ) {
        Text("Réglages", style = MaterialTheme.typography.headlineMedium)
        Text(
            "Informations sur l'application et sa base de données.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Spacer(Modifier.height(16.dp))
        Surface(
            color = MaterialTheme.colorScheme.primaryContainer,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.Top) {
                Icon(
                    Icons.Filled.CheckCircle,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(
                        "Données embarquées, aucune connexion nécessaire",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "La base des médicaments est installée avec l'application. " +
                            "Le scan et la recherche fonctionnent entièrement hors ligne.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
        }

        SectionTitre("Version")
        Text(
            "Armoire ${BuildConfig.VERSION_NAME}",
            style = MaterialTheme.typography.bodyLarge,
        )
        Text(
            "Build ${BuildConfig.VERSION_CODE}",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        SectionTitre("Source des données")
        Text(
            "Base publique des médicaments (BDPM), publiée par l'ANSM.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(6.dp))
        TextButton(
            onClick = {
                ouvrirLien("https://base-donnees-publique.medicaments.gouv.fr")
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(Icons.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("base-donnees-publique.medicaments.gouv.fr")
        }

        SectionTitre("Base de données")
        Text(
            if (baseLe.isNullOrBlank()) "Base installée avec l'application"
            else "Base installée : $baseLe",
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(
            "Vérification automatique au lancement, au plus une fois par 24 h.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val dispo = baseDispo
        when {
            dispo == null -> Text(
                "Version publiée indisponible (hors ligne ?).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            baseLe != null && dispo.baseLe <= baseLe.orEmpty() -> Text(
                "À jour (publiée le ${dispo.baseLe}).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            else -> {
                Text(
                    "Nouvelle base disponible : ${dispo.baseLe}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = {
                        majBaseEnCours = true
                        baseMessage = "Téléchargement…"
                        scope.launch {
                            try {
                                MajBase.installer(context, store, dispo) { etape ->
                                    baseMessage = etape
                                }
                                baseLe = store.baseLe()
                                baseDispo = MajBase.disponible()
                                baseMessage = null
                                Toast.makeText(
                                    context,
                                    "Base mise à jour : ${baseLe ?: dispo.baseLe}.",
                                    Toast.LENGTH_LONG,
                                ).show()
                            } catch (e: Exception) {
                                baseMessage = e.message ?: "Mise à jour impossible."
                            } finally {
                                majBaseEnCours = false
                            }
                        }
                    },
                    enabled = !majBaseEnCours,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (majBaseEnCours) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(if (majBaseEnCours) "Mise à jour en cours…" else "Mettre à jour la base")
                }
            }
        }
        baseMessage?.let {
            Spacer(Modifier.height(6.dp))
            Text(it, style = MaterialTheme.typography.bodySmall)
        }
        Text(
            "Seules les données des médicaments sont remplacées. Ton armoire et tes " +
                "rappels ne sont pas touchés.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        SectionTitre("Mise à jour")
        Text(
            "Internet sert à trois choses : vérifier la mise à jour, télécharger " +
                "une nouvelle base de médicaments, et identifier un produit non " +
                "médicamenteux scanné. Les mises à jour viennent des releases GitHub du projet.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(10.dp))
        OutlinedButton(
            onClick = { verifierMiseAJour() },
            enabled = !verifEnCours && !installationEnCours,
            modifier = Modifier.fillMaxWidth(),
        ) {
            if (verifEnCours) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                )
                Spacer(Modifier.width(8.dp))
            } else {
                Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
            }
            Text(if (verifEnCours) "Vérification…" else "Vérifier les mises à jour")
        }

        verifMessage?.let {
            Spacer(Modifier.height(8.dp))
            Text(
                it,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        // Repli si l'installation automatique est bloquée par le téléphone.
        TextButton(
            onClick = { ouvrirLien("https://github.com/ClawFabriceH92/armoire/releases/latest") },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(Icons.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Ouvrir la page de téléchargement")
        }

        update?.let { info ->
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = {
                    installationEnCours = true
                    scope.launch {
                        try {
                            UpdateChecker.installerMiseAJour(context, info)
                        } catch (e: Exception) {
                            verifMessage = "Téléchargement impossible : ${e.message}"
                        } finally {
                            installationEnCours = false
                        }
                    }
                },
                enabled = !installationEnCours,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (installationEnCours) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                    )
                    Spacer(Modifier.width(8.dp))
                }
                Text(
                    if (installationEnCours) {
                        "Téléchargement…"
                    } else {
                        "Télécharger et installer ${info.tag}"
                    }
                )
            }
        }

        SectionTitre("À propos")
        Text(
            "Armoire — scanner une boîte, comprendre le médicament, suivre les péremptions.",
            style = MaterialTheme.typography.bodyMedium,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            "Cette application n'est pas un dispositif médical : en cas de doute, " +
                "parle à ton pharmacien ou à ton médecin.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
