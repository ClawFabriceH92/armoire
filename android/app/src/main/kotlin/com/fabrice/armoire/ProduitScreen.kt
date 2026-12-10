package com.fabrice.armoire

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SearchOff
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

private sealed interface EtatProduit {
    data object Chargement : EtatProduit
    data class Trouve(val produit: ProduitExterne) : EtatProduit
    data class Inconnu(val detail: String) : EtatProduit
    data class Erreur(val detail: String) : EtatProduit
}

/**
 * Écran de repli quand le code scanné n'existe pas dans la base médicament.
 * Le produit est cherché dans Open Food Facts ; l'utilisateur peut toujours
 * l'ajouter manuellement s'il n'y figure pas.
 */
@Composable
fun ProduitScreen(
    store: LocalStore,
    code: String,
    onRetour: () -> Unit,
    onAjoute: () -> Unit,
) {
    var tentative by remember { mutableIntStateOf(0) }
    var etat by remember(code) { mutableStateOf<EtatProduit>(EtatProduit.Chargement) }

    var dialoguePeremption by remember { mutableStateOf(false) }
    var dialogueManuel by remember { mutableStateOf(false) }
    var enregistrement by remember { mutableStateOf(false) }
    var erreurAjout by remember { mutableStateOf<String?>(null) }

    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    LaunchedEffect(code, tentative) {
        etat = EtatProduit.Chargement
        etat = when (val resultat = OpenFoodFacts.chercher(code)) {
            is OpenFoodFacts.Resultat.Trouve -> EtatProduit.Trouve(resultat.produit)
            OpenFoodFacts.Resultat.Inconnu -> EtatProduit.Inconnu(
                "Ce code n'est pas référencé dans Open Food Facts."
            )
            is OpenFoodFacts.Resultat.Erreur -> EtatProduit.Erreur(resultat.message)
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Produit scanné") },
                navigationIcon = {
                    IconButton(onClick = onRetour) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Retour")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            if (etat !is EtatProduit.Erreur) {
                Text(
                    "Ce code ne correspond pas à un médicament référencé.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }

            when (val courant = etat) {
                EtatProduit.Chargement -> Column(
                    Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(16.dp))
                    Text(
                        "Recherche du produit…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                is EtatProduit.Trouve -> CarteProduitExterne(
                    produit = courant.produit,
                    onAjouter = {
                        erreurAjout = null
                        dialoguePeremption = true
                    },
                )

                is EtatProduit.Erreur -> Column(
                    Modifier
                        .fillMaxSize()
                        .padding(horizontal = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        Icons.Filled.CloudOff,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(56.dp),
                    )
                    Spacer(Modifier.height(16.dp))
                    Text(
                        "Connexion impossible",
                        style = MaterialTheme.typography.titleLarge,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        courant.detail,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Le produit n'a pas pu être vérifié : ce n'est pas la " +
                            "preuve qu'il n'existe pas.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(20.dp))
                    Button(
                        onClick = { tentative++ },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Réessayer")
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = {
                            erreurAjout = null
                            dialogueManuel = true
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Ajouter manuellement")
                    }
                }

                is EtatProduit.Inconnu -> Column(
                    Modifier
                        .fillMaxSize()
                        .padding(horizontal = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        Icons.Filled.SearchOff,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(56.dp),
                    )
                    Spacer(Modifier.height(16.dp))
                    Text(
                        "Produit non référencé",
                        style = MaterialTheme.typography.titleLarge,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        courant.detail,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Tu peux réessayer, ou enregistrer ce produit toi-même " +
                            "dans ton armoire.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(20.dp))
                    Button(
                        onClick = { tentative++ },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Réessayer")
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = {
                            erreurAjout = null
                            dialogueManuel = true
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Ajouter manuellement")
                    }
                }
            }
        }
    }

    if (dialoguePeremption) {
        val produit = (etat as? EtatProduit.Trouve)?.produit
        if (produit != null) {
            DialoguePeremptionProduit(
                enCours = enregistrement,
                erreur = erreurAjout,
                onAnnuler = { if (!enregistrement) dialoguePeremption = false },
                onValider = { peremption ->
                    enregistrement = true
                    erreurAjout = null
                    scope.launch {
                        try {
                            store.ajouterHorsBase(
                                libelle = produit.libelle,
                                code = produit.code,
                                peremption = peremption,
                            )
                            dialoguePeremption = false
                            Toast.makeText(
                                context,
                                "Produit ajouté à ton armoire.",
                                Toast.LENGTH_SHORT,
                            ).show()
                            onAjoute()
                        } catch (e: Exception) {
                            erreurAjout = e.message ?: "Ajout impossible."
                        } finally {
                            enregistrement = false
                        }
                    }
                },
            )
        }
    }

    if (dialogueManuel) {
        DialogueAjoutManuel(
            titre = "Ajouter manuellement",
            codeInitial = code,
            codeModifiable = false,
            enCours = enregistrement,
            erreur = erreurAjout,
            onAnnuler = { if (!enregistrement) dialogueManuel = false },
            onValider = { nom, codeSaisi, peremption ->
                enregistrement = true
                erreurAjout = null
                scope.launch {
                    try {
                        store.ajouterHorsBase(
                            libelle = nom,
                            code = codeSaisi,
                            peremption = peremption,
                        )
                        dialogueManuel = false
                        Toast.makeText(
                            context,
                            "Produit ajouté à ton armoire.",
                            Toast.LENGTH_SHORT,
                        ).show()
                        onAjoute()
                    } catch (e: Exception) {
                        erreurAjout = e.message ?: "Ajout impossible."
                    } finally {
                        enregistrement = false
                    }
                }
            },
        )
    }
}

@Composable
private fun CarteProduitExterne(
    produit: ProduitExterne,
    onAjouter: () -> Unit,
) {
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text(
                        produit.nom,
                        style = MaterialTheme.typography.headlineSmall,
                    )
                    if (!produit.marque.isNullOrBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            produit.marque,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (!produit.quantite.isNullOrBlank()) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            produit.quantite,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Surface(
                        color = Semantique.OrangeFond,
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Text(
                            "Complément alimentaire ou produit non médicamenteux",
                            style = MaterialTheme.typography.labelLarge,
                            color = Semantique.OrangeTexte,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Code-barres : ${produit.code}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        item {
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        Icons.Filled.Info,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "Donnée non issue de la BDPM",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        item {
            Button(
                onClick = onAjouter,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Ajouter à mon armoire")
            }
        }

        item {
            Text(
                "Ce produit n'a pas de fiche médicament : il sera enregistré dans ton " +
                    "armoire avec sa date de péremption, sans indications ni posologie.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
