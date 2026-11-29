package com.fabrice.armoire

import android.widget.Toast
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material.icons.filled.TextSnippet
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * Résultats de la reconnaissance de texte sur une photo de boîte.
 * L'utilisateur doit toujours valider : aucune fiche ne s'ouvre automatiquement.
 */
@Composable
fun CorrespondancesScreen(
    store: LocalStore,
    texte: String,
    onRetour: () -> Unit,
    onOuvrirFiche: (String) -> Unit,
    onAjouter: () -> Unit,
) {
    var resultats by remember { mutableStateOf<List<CorrespondanceOcr>?>(null) }
    var erreur by remember { mutableStateOf<String?>(null) }
    var texteDeplie by remember { mutableStateOf(false) }
    var dialogueManuel by remember { mutableStateOf(false) }
    var ajoutEnCours by remember { mutableStateOf(false) }
    var erreurAjout by remember { mutableStateOf<String?>(null) }

    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    LaunchedEffect(texte) {
        try {
            resultats = store.rechercherParTexte(texte)
        } catch (e: Exception) {
            erreur = e.message ?: "Recherche impossible dans la base."
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Correspondances") },
                navigationIcon = {
                    IconButton(onClick = onRetour) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Retour")
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(12.dp),
                    onClick = { texteDeplie = !texteDeplie },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Filled.TextSnippet,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "Texte reconnu sur la photo",
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.weight(1f),
                            )
                            Icon(
                                if (texteDeplie) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                contentDescription = if (texteDeplie) "Replier" else "Déplier",
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            if (texteDeplie) texte else texte.replace(Regex("\\s+"), " ").take(90) + "…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            when {
                erreur != null -> item {
                    ErrorPanel(erreur!!, onRetry = {
                        erreur = null
                        scope.launch {
                            try {
                                resultats = store.rechercherParTexte(texte)
                            } catch (e: Exception) {
                                erreur = e.message
                            }
                        }
                    })
                }

                resultats == null -> item {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(32.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator()
                    }
                }

                resultats!!.isEmpty() -> item {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(
                            Icons.Filled.SearchOff,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(56.dp),
                        )
                        Spacer(Modifier.height(16.dp))
                        Text(
                            "Aucun médicament reconnu sur cette photo",
                            style = MaterialTheme.typography.titleLarge,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "La photo est peut-être floue, mal cadrée, ou le produit " +
                                "n'est pas un médicament de la base. Tu peux réessayer " +
                                "ou enregistrer le produit manuellement.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(20.dp))
                        Button(
                            onClick = onRetour,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(
                                Icons.Filled.PhotoCamera,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Reprendre une photo")
                        }
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = {
                                erreurAjout = null
                                dialogueManuel = true
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(
                                Icons.Filled.Add,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Ajouter manuellement")
                        }
                    }
                }

                else -> {
                    item {
                        Text(
                            "Propositions à vérifier sur la boîte avant d'ouvrir une fiche. " +
                                "Un OCR peut confondre deux spécialités proches.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    items(resultats!!, key = { it.cis }) { correspondance ->
                        CarteCorrespondance(
                            correspondance = correspondance,
                            onOuvrir = { onOuvrirFiche(correspondance.cis) },
                        )
                    }
                    item {
                        Spacer(Modifier.height(6.dp))
                        OutlinedButton(
                            onClick = onRetour,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(
                                Icons.Filled.PhotoCamera,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Reprendre une photo")
                        }
                    }
                }
            }
        }
    }

    if (dialogueManuel) {
        DialogueAjoutManuel(
            titre = "Ajouter manuellement",
            codeInitial = null,
            codeModifiable = true,
            enCours = ajoutEnCours,
            erreur = erreurAjout,
            onAnnuler = { if (!ajoutEnCours) dialogueManuel = false },
            onValider = { nom, code, peremption ->
                ajoutEnCours = true
                erreurAjout = null
                scope.launch {
                    try {
                        store.ajouterHorsBase(
                            libelle = nom,
                            code = code,
                            peremption = peremption,
                        )
                        dialogueManuel = false
                        Toast.makeText(
                            context,
                            "Produit ajouté à ton armoire.",
                            Toast.LENGTH_SHORT,
                        ).show()
                        onAjouter()
                    } catch (e: Exception) {
                        erreurAjout = e.message ?: "Ajout impossible."
                    } finally {
                        ajoutEnCours = false
                    }
                }
            },
        )
    }
}

@Composable
private fun CarteCorrespondance(
    correspondance: CorrespondanceOcr,
    onOuvrir: () -> Unit,
) {
    val nombre = correspondance.motsTrouves.size
    val phrase = "$nombre mot${if (nombre > 1) "s" else ""} " +
        "reconnu${if (nombre > 1) "s" else ""} sur ${correspondance.motsTotal}"

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp)) {
            Text(
                correspondance.denomination,
                style = MaterialTheme.typography.titleMedium,
            )
            if (!correspondance.forme.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    correspondance.forme,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                phrase,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
            if (correspondance.motsTrouves.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    "Mots trouvés : ${correspondance.motsTrouves.joinToString(", ")}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(10.dp))
            OutlinedButton(
                onClick = onOuvrir,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Voir la fiche")
            }
        }
    }
}
