package com.fabrice.armoire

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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** Écran 5 — réglages serveur, clé API, test de connexion et mises à jour. */
@Composable
fun SettingsScreen(prefs: Prefs, api: ArmoireApi) {
    var url by remember { mutableStateOf(prefs.serverUrl) }
    var cle by remember { mutableStateOf(prefs.apiKey) }
    var cleVisible by remember { mutableStateOf(false) }

    var testEnCours by remember { mutableStateOf(false) }
    var testOk by remember { mutableStateOf<Boolean?>(null) }
    var testMessage by remember { mutableStateOf<String?>(null) }

    var verifEnCours by remember { mutableStateOf(false) }
    var verifMessage by remember { mutableStateOf<String?>(null) }
    var update by remember { mutableStateOf<UpdateChecker.UpdateInfo?>(null) }
    var installationEnCours by remember { mutableStateOf(false) }

    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    fun tester() {
        prefs.enregistrer(url, cle)
        url = prefs.serverUrl
        testEnCours = true
        testMessage = null
        testOk = null
        scope.launch {
            try {
                val sante = api.health()
                testOk = sante.ok
                testMessage = "Connexion réussie · ${sante.medicaments} médicaments, " +
                    "${sante.presentations} présentations, ${sante.fiches} fiches."
            } catch (e: Exception) {
                testOk = false
                testMessage = e.message ?: "Connexion impossible."
            } finally {
                testEnCours = false
            }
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
            "Connexion au serveur et mises à jour de l'application.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        SectionTitre("Serveur")
        OutlinedTextField(
            value = url,
            onValueChange = {
                url = it
                prefs.serverUrl = it
            },
            label = { Text("URL du serveur") },
            placeholder = { Text(Prefs.DEFAULT_URL) },
            singleLine = true,
            supportingText = { Text("Exemple : ${Prefs.DEFAULT_URL}") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = cle,
            onValueChange = {
                cle = it
                prefs.apiKey = it
            },
            label = { Text("Clé API") },
            singleLine = true,
            visualTransformation = if (cleVisible) {
                VisualTransformation.None
            } else {
                PasswordVisualTransformation()
            },
            trailingIcon = {
                IconButton(onClick = { cleVisible = !cleVisible }) {
                    Icon(
                        if (cleVisible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                        contentDescription = if (cleVisible) "Masquer la clé" else "Afficher la clé",
                    )
                }
            },
            supportingText = { Text("Envoyée dans l'en-tête X-API-Key. Reste sur ce téléphone.") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(4.dp))
        Text(
            "Les réglages sont enregistrés automatiquement.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Spacer(Modifier.height(14.dp))
        Button(
            onClick = { tester() },
            enabled = !testEnCours,
            modifier = Modifier.fillMaxWidth(),
        ) {
            if (testEnCours) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                )
                Spacer(Modifier.width(8.dp))
            } else {
                Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
            }
            Text(if (testEnCours) "Test en cours…" else "Tester la connexion")
        }

        testMessage?.let { message ->
            Spacer(Modifier.height(10.dp))
            val ok = testOk == true
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(4.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Icon(
                    if (ok) Icons.Filled.CheckCircle else Icons.Filled.Warning,
                    contentDescription = null,
                    tint = if (ok) Semantique.VertTexte else MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (ok) Semantique.VertTexte else MaterialTheme.colorScheme.error,
                )
            }
        }

        SectionTitre("Mise à jour")
        Text(
            "Armoire ${BuildConfig.VERSION_NAME}",
            style = MaterialTheme.typography.bodyLarge,
        )
        Text(
            "Les mises à jour sont téléchargées depuis les releases GitHub du projet.",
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
            "Les données proviennent de la base publique des médicaments (BDPM). " +
                "Cette application n'est pas un dispositif médical : en cas de doute, " +
                "parle à ton pharmacien ou à ton médecin.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            "Version ${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
