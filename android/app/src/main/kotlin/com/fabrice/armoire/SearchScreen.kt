package com.fabrice.armoire

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import kotlinx.coroutines.launch

/** Écran 3 — recherche par nom, substance ou symptôme. */
@Composable
fun SearchScreen(
    store: LocalStore,
    onOuvrirFiche: (String) -> Unit,
) {
    var requete by rememberSaveable { mutableStateOf("") }
    var sansOrdonnance by rememberSaveable { mutableStateOf(false) }
    var resultats by remember { mutableStateOf<List<SearchResult>?>(null) }
    var symptome by remember { mutableStateOf(false) }
    var termeCherche by remember { mutableStateOf("") }
    var chargement by remember { mutableStateOf(false) }
    var erreur by remember { mutableStateOf<String?>(null) }

    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current

    fun chercher() {
        val q = requete.trim()
        if (q.length < LocalStore.LONGUEUR_MIN_RECHERCHE) {
            erreur = "Saisis au moins ${LocalStore.LONGUEUR_MIN_RECHERCHE} caractères."
            return
        }
        focus.clearFocus()
        chargement = true
        erreur = null
        scope.launch {
            try {
                val reponse = store.rechercher(q, sansOrdonnance)
                resultats = reponse.resultats
                symptome = reponse.symptome
                termeCherche = reponse.terme
            } catch (e: ArmoireException) {
                erreur = e.message
            } catch (e: Exception) {
                erreur = "Recherche impossible : ${e.message ?: "erreur inconnue"}"
            } finally {
                chargement = false
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp)) {
            Text("Recherche", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = requete,
                onValueChange = {
                    requete = it
                    if (erreur != null) erreur = null
                },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Nom, substance ou symptôme") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = {
                    if (requete.isNotEmpty()) {
                        IconButton(onClick = { requete = "" }) {
                            Icon(Icons.Filled.Clear, contentDescription = "Effacer")
                        }
                    }
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { chercher() }),
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "Sans ordonnance uniquement",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Text(
                        "Utile pour trouver un conseil en pharmacie.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = sansOrdonnance,
                    onCheckedChange = {
                        sansOrdonnance = it
                        if (resultats != null && requete.trim().length >= 2) chercher()
                    },
                )
            }
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = { chercher() },
                enabled = !chargement,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Rechercher")
            }
            Spacer(Modifier.height(8.dp))
        }

        when {
            chargement -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                CircularProgressIndicator(Modifier.padding(32.dp))
            }

            erreur != null -> ErrorPanel(erreur!!, onRetry = { chercher() })

            resultats == null -> {
                Column(
                    Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp),
                ) {
                    Text(
                        "Exemples : un nom commercial, une substance (paracétamol, anastrozole) " +
                            "ou un symptôme (toux, douleur, allergie).",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf("paracétamol", "toux", "allergie", "douleur").forEach { exemple ->
                            AssistChip(
                                onClick = {
                                    requete = exemple
                                    chercher()
                                },
                                label = { Text(exemple) },
                            )
                        }
                    }
                }
            }

            resultats!!.isEmpty() -> EmptyState(
                icone = Icons.Filled.Search,
                titre = "Aucun résultat",
                message = "Rien ne correspond à « $termeCherche »" +
                    if (sansOrdonnance) " parmi les médicaments sans ordonnance." else ".",
                action = {
                    if (sansOrdonnance) {
                        Button(onClick = {
                            sansOrdonnance = false
                            chercher()
                        }) { Text("Chercher aussi avec ordonnance") }
                    }
                },
            )

            else -> {
                val liste = resultats!!
                LazyColumn(
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item {
                        Text(
                            "${liste.size} résultat${if (liste.size > 1) "s" else ""}" +
                                if (symptome) " · recherche par symptôme" else "",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 4.dp),
                        )
                    }
                    items(liste, key = { it.cis }) { resultat ->
                        Card(
                            onClick = { onOuvrirFiche(resultat.cis) },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(Modifier.padding(14.dp)) {
                                Text(
                                    resultat.denomination,
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                if (!resultat.forme.isNullOrBlank()) {
                                    Text(
                                        resultat.forme!!,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                val extrait = extraitAnnote(resultat.extrait)
                                if (extrait.isNotEmpty()) {
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        extrait,
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Spacer(Modifier.height(8.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    BadgeOrdonnance(resultat.sansOrdonnance)
                                    if (resultat.dansBibliotheque != null) {
                                        BadgeArmoire()
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
