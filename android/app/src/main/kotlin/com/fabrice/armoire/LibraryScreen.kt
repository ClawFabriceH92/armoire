package com.fabrice.armoire

import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** Écran 4 — armoire personnelle, triée par péremption. */
@Composable
fun LibraryScreen(
    store: LocalStore,
    onOuvrirFiche: (String, String?) -> Unit,
    onAllerScanner: () -> Unit,
) {
    var boites by remember { mutableStateOf<List<Boite>?>(null) }
    var chargement by remember { mutableStateOf(true) }
    var erreur by remember { mutableStateOf<String?>(null) }
    var aSupprimer by remember { mutableStateOf<Boite?>(null) }
    var suppressionEnCours by remember { mutableStateOf(false) }

    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    fun charger() {
        chargement = true
        erreur = null
        scope.launch {
            try {
                boites = store.library().sortedWith(
                    compareBy<Boite> { it.peremption.isNullOrBlank() }
                        .thenBy { it.peremption ?: "9999-99" }
                )
            } catch (e: ArmoireException) {
                erreur = e.message
            } catch (e: Exception) {
                erreur = "Chargement impossible : ${e.message ?: "erreur inconnue"}"
            } finally {
                chargement = false
            }
        }
    }

    LaunchedEffect(Unit) { charger() }

    val toutes = boites.orEmpty()
    val aSurveiller = toutes.count { it.statut == "bientot" || it.statut == "perime" }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Mon armoire", style = MaterialTheme.typography.headlineMedium)
                Text(
                    if (boites == null) "Chargement…" else
                        "${toutes.size} boîte${if (toutes.size > 1) "s" else ""}" +
                            if (aSurveiller > 0) " · $aSurveiller à surveiller" else "",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = { charger() }, enabled = !chargement) {
                Icon(Icons.Filled.Refresh, contentDescription = "Rafraîchir")
            }
            IconButton(onClick = onAllerScanner) {
                Icon(Icons.Filled.Add, contentDescription = "Scanner une boîte")
            }
        }
        Spacer(Modifier.height(8.dp))

        when {
            chargement && boites == null -> LoadingBox("Chargement de ton armoire…")

            erreur != null -> ErrorPanel(erreur!!, onRetry = { charger() })

            toutes.isEmpty() -> EmptyState(
                icone = Icons.Filled.Inventory2,
                titre = "Ton armoire est vide",
                message = "Scanne une boîte de médicament ou cherche-la par son nom " +
                    "pour suivre sa péremption ici.",
                action = {
                    Button(onClick = onAllerScanner) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Scanner une boîte")
                    }
                },
            )

            else -> LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(toutes, key = { it.id }) { boite ->
                    CarteBoite(
                        boite = boite,
                        onClick = {
                            val cis = boite.cis
                            if (cis.isNullOrBlank()) {
                                Toast.makeText(
                                    context,
                                    "Fiche indisponible pour cette boîte.",
                                    Toast.LENGTH_SHORT,
                                ).show()
                            } else {
                                onOuvrirFiche(cis, boite.cip13)
                            }
                        },
                        onLongClick = { aSupprimer = boite },
                    )
                }
                item {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Appui long sur une boîte pour la retirer de l'armoire.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }

    aSupprimer?.let { boite ->
        AlertDialog(
            onDismissRequest = { if (!suppressionEnCours) aSupprimer = null },
            title = { Text("Retirer cette boîte ?") },
            text = {
                Column {
                    Text(
                        boite.denomination,
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Péremption ${formaterPeremption(boite.peremption)}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        suppressionEnCours = true
                        scope.launch {
                            try {
                                store.supprimerBoite(boite.id)
                                boites = boites?.filterNot { it.id == boite.id }
                                aSupprimer = null
                                Toast.makeText(
                                    context,
                                    "Boîte retirée de l'armoire.",
                                    Toast.LENGTH_SHORT,
                                ).show()
                            } catch (e: Exception) {
                                Toast.makeText(
                                    context,
                                    e.message ?: "Suppression impossible.",
                                    Toast.LENGTH_LONG,
                                ).show()
                            } finally {
                                suppressionEnCours = false
                            }
                        }
                    },
                    enabled = !suppressionEnCours,
                ) {
                    Text("Retirer", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { aSupprimer = null },
                    enabled = !suppressionEnCours,
                ) { Text("Annuler") }
            },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CarteBoite(
    boite: Boite,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val (fond, texte) = when (boite.statut) {
        "perime" -> Semantique.RougeFond to Semantique.RougeTexte
        "bientot" -> Semantique.OrangeFond to Semantique.OrangeTexte
        "ok" -> Semantique.VertFond to Semantique.VertTexte
        else -> MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .width(6.dp)
                    .height(52.dp)
                    .background(fond, RoundedCornerShape(3.dp))
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    boite.denomination,
                    style = MaterialTheme.typography.titleMedium,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    "Péremption ${formaterPeremption(boite.peremption)}" +
                        if (boite.quantite > 1) " · ${boite.quantite} boîtes" else "",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Badge(libelleStatut(boite.statut), fond, texte)
                    if (!boite.surOrdonnance) {
                        Badge("Sans ordonnance", Semantique.VertFond, Semantique.VertTexte)
                    }
                }
            }
        }
    }
}
