package com.fabrice.armoire

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.launch
import java.util.Locale

/** Ce qu'un rappel doit savoir en plus de l'heure : combien, et pendant combien de jours. */
private data class ReglageRappel(
    val boite: Boite,
    val heure: String,
    val quantite: String = "",
    val jours: Int = 0,
    val heures: List<String> = emptyList(),
)

/** Écran 4 — armoire personnelle, prises et rappels. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    store: LocalStore,
    onOuvrirFiche: (String, String?) -> Unit,
    onAllerScanner: () -> Unit,
    onOuvrirOrdonnance: () -> Unit = {},
) {
    var boites by remember { mutableStateOf<List<Boite>?>(null) }
    var chargement by remember { mutableStateOf(true) }
    var erreur by remember { mutableStateOf<String?>(null) }
    var aSupprimer by remember { mutableStateOf<Boite?>(null) }
    var suppressionEnCours by remember { mutableStateOf(false) }
    var dialogueManuel by remember { mutableStateOf(false) }
    var ajoutEnCours by remember { mutableStateOf(false) }
    var erreurAjout by remember { mutableStateOf<String?>(null) }
    var boiteHorsBase by remember { mutableStateOf<Boite?>(null) }

    var boiteRappel by remember { mutableStateOf<Boite?>(null) }
    var boitePicker by remember { mutableStateOf<Boite?>(null) }
    var boiteTraitement by remember { mutableStateOf<ReglageRappel?>(null) }
    var boiteStock by remember { mutableStateOf<Boite?>(null) }
    var stockEnCours by remember { mutableStateOf(false) }
    var erreurStock by remember { mutableStateOf<String?>(null) }
    var attentePermission by remember { mutableStateOf<ReglageRappel?>(null) }
    var explicationNotif by remember { mutableStateOf(false) }

    var historiqueBoite by remember { mutableStateOf<Boite?>(null) }
    var historique by remember { mutableStateOf<List<Prise>?>(null) }
    var historiqueEnCours by remember { mutableStateOf(false) }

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

    fun enregistrerPrise(boite: Boite) {
        scope.launch {
            try {
                store.enregistrerPrise(boite.id, boite.cis)
                charger()
                Toast.makeText(context, "Prise enregistrée.", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(
                    context,
                    e.message ?: "Enregistrement impossible.",
                    Toast.LENGTH_LONG,
                ).show()
            }
        }
    }

    fun ouvrirHistorique(boite: Boite) {
        historiqueBoite = boite
        historique = null
        historiqueEnCours = true
        scope.launch {
            try {
                historique = store.historiquePrises(boite.id)
            } catch (e: Exception) {
                historique = emptyList()
                Toast.makeText(context, e.message ?: "Historique indisponible.", Toast.LENGTH_LONG).show()
            } finally {
                historiqueEnCours = false
            }
        }
    }

    fun supprimerPrise(prise: Prise) {
        if (historiqueEnCours) return
        historiqueEnCours = true
        scope.launch {
            try {
                store.supprimerPrise(prise.id)
                historique = store.historiquePrises(prise.boiteId)
                charger()
            } catch (e: Exception) {
                Toast.makeText(context, e.message ?: "Suppression impossible.", Toast.LENGTH_LONG).show()
            } finally {
                historiqueEnCours = false
            }
        }
    }

    fun desactiverRappel(boite: Boite) {
        scope.launch {
            try {
                store.mettreAJourRappel(boite.id, null, false)
                Rappels.annuler(context, boite.id)
                boiteRappel = null
                charger()
                Toast.makeText(context, "Rappel désactivé.", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(context, e.message ?: "Désactivation impossible.", Toast.LENGTH_LONG).show()
            }
        }
    }

    val activerRappel: (ReglageRappel) -> Unit = { reglage ->
        scope.launch {
            try {
                val boite = reglage.boite
                val quantite = reglage.quantite.trim().ifBlank { null }
                // La date de début sert à afficher « jour 3/7 » dans la notification.
                // On la conserve si le traitement a déjà commencé : la modifier
                // ferait repartir le compteur à « jour 1 » et repousserait la fin.
                val debut = boite.rappelDebut?.takeIf { it.isNotBlank() }
                    ?: java.time.LocalDate.now().toString()
                val heures = reglage.heures.ifEmpty { listOf(reglage.heure) }
                store.mettreAJourRappel(
                    boite.id, reglage.heure, true, quantite, reglage.jours, debut, heures,
                )
                Rappels.creerCanal(context)
                Rappels.programmerProchain(
                    context,
                    boite.id,
                    reglage.heure,
                    boite.denomination,
                    boite.cis,
                    quantite,
                    reglage.jours,
                    debut,
                    heures,
                )
                charger()
                val duree = if (reglage.jours > 0) " pendant ${reglage.jours} jours" else ""
                Toast.makeText(
                    context,
                    "Rappel activé à ${reglage.heure}$duree.",
                    Toast.LENGTH_SHORT,
                ).show()
            } catch (e: Exception) {
                Toast.makeText(context, e.message ?: "Rappel impossible.", Toast.LENGTH_LONG).show()
            }
        }
    }

    val lanceurNotifications = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { accordee ->
        val attente = attentePermission
        attentePermission = null
        if (accordee && attente != null) {
            activerRappel(attente)
        } else if (!accordee) {
            explicationNotif = true
        }
    }

    fun demanderRappel(reglage: ReglageRappel) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            attentePermission = reglage
            lanceurNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            activerRappel(reglage)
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
            IconButton(onClick = onOuvrirOrdonnance) {
                Icon(Icons.Filled.DocumentScanner, contentDescription = "Lire une ordonnance")
            }
            IconButton(onClick = { charger() }, enabled = !chargement) {
                Icon(Icons.Filled.Refresh, contentDescription = "Rafraîchir")
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(
                onClick = onAllerScanner,
                modifier = Modifier.weight(1f),
            ) {
                Icon(
                    Icons.Filled.QrCodeScanner,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text("Scanner")
            }
            OutlinedButton(
                onClick = {
                    erreurAjout = null
                    dialogueManuel = true
                },
                modifier = Modifier.weight(1f),
            ) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("+ Ajouter")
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
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Button(onClick = onAllerScanner) {
                            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Scanner une boîte")
                        }
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(onClick = {
                            erreurAjout = null
                            dialogueManuel = true
                        }) {
                            Text("Ajouter manuellement")
                        }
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
                                boiteHorsBase = boite
                            } else {
                                onOuvrirFiche(cis, boite.cip13)
                            }
                        },
                        onLongClick = { aSupprimer = boite },
                        onJaiPris = { enregistrerPrise(boite) },
                        onHistorique = { ouvrirHistorique(boite) },
                        onStock = {
                            erreurStock = null
                            boiteStock = boite
                        },
                        onRappel = {
                            if (boite.rappelActif) boiteRappel = boite else boitePicker = boite
                        },
                    )
                }
                item {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Appui long sur une boîte pour la retirer. " +
                            "La cloche programme un rappel quotidien.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }

    // ---------------------------------------------------------- suppression

    aSupprimer?.let { boite ->
        AlertDialog(
            onDismissRequest = { if (!suppressionEnCours) aSupprimer = null },
            title = { Text("Retirer cette boîte ?") },
            text = {
                Column {
                    Text(boite.denomination, style = MaterialTheme.typography.titleMedium)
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
                                Rappels.annuler(context, boite.id)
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

    // ---------------------------------------------------------- stock

    boiteStock?.let { boite ->
        DialogueStock(
            titre = "Comprimés restants",
            restantsActuels = boite.comprimesRestants,
            enCours = stockEnCours,
            erreur = erreurStock,
            onAnnuler = { if (!stockEnCours) boiteStock = null },
            onValider = { restants ->
                stockEnCours = true
                erreurStock = null
                scope.launch {
                    try {
                        store.corrigerComprimes(boite.id, restants)
                        boiteStock = null
                        charger()
                        Toast.makeText(context, "Stock mis à jour.", Toast.LENGTH_SHORT).show()
                    } catch (e: Exception) {
                        erreurStock = e.message ?: "Correction impossible."
                    } finally {
                        stockEnCours = false
                    }
                }
            },
        )
    }

    // ---------------------------------------------------------- rappels

    boiteRappel?.let { boite ->
        AlertDialog(
            onDismissRequest = { boiteRappel = null },
            title = { Text("Rappel de prise") },
            text = {
                val quantite = boite.rappelQuantite
                val duree = if (boite.rappelJours > 0) {
                    "pendant ${boite.rappelJours} jours, jour actuel " +
                        Rappels.jourDeTraitement(boite.rappelDebut) + "/" + boite.rappelJours
                } else {
                    "sans date de fin"
                }
                Text(
                    buildString {
                        val moments = boite.rappelHeures.ifEmpty { listOf(boite.rappelHeure ?: "?") }
                        append("Rappel chaque jour à ${moments.joinToString(", ")}, $duree.")
                        if (!quantite.isNullOrBlank()) append("\nQuantité : $quantite")
                    },
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    boitePicker = boite
                    boiteRappel = null
                }) { Text("Modifier l'heure") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { desactiverRappel(boite) }) {
                        Text("Désactiver", color = MaterialTheme.colorScheme.error)
                    }
                    TextButton(onClick = { boiteRappel = null }) { Text("Annuler") }
                }
            },
        )
    }

    boitePicker?.let { boite ->
        val (heure, minute) = heureRappel(boite.rappelHeure)
        val etat = rememberTimePickerState(
            initialHour = heure,
            initialMinute = minute,
            is24Hour = true,
        )
        AlertDialog(
            onDismissRequest = { boitePicker = null },
            title = { Text("Heure du rappel") },
            text = {
                TimePicker(state = etat)
            },
            confirmButton = {
                TextButton(onClick = {
                    val choisie = String.format(Locale.US, "%02d:%02d", etat.hour, etat.minute)
                    boitePicker = null
                    boiteTraitement = ReglageRappel(
                        boite = boite,
                        heure = choisie,
                        quantite = boite.rappelQuantite.orEmpty(),
                        jours = boite.rappelJours,
                        // Remplace l'ancienne heure par celle choisie : sans cela,
                        // une nouvelle heure n'entrait jamais dans une liste déjà
                        // remplie et l'écran affichait une heure non programmée.
                        heures = Rappels.heuresApresModification(
                            boite.rappelHeures,
                            boite.rappelHeure,
                            choisie,
                        ),
                    )
                }) { Text("Suivant") }
            },
            dismissButton = {
                TextButton(onClick = { boitePicker = null }) { Text("Annuler") }
            },
        )
    }

    boiteTraitement?.let { reglage ->
        var quantite by remember(reglage) { mutableStateOf(reglage.quantite) }
        var joursTexte by remember(reglage) {
            mutableStateOf(if (reglage.jours > 0) reglage.jours.toString() else "")
        }
        var doseMax by remember(reglage.boite.cis) { mutableStateOf<String?>(null) }
        LaunchedEffect(reglage.boite.cis) {
            val cis = reglage.boite.cis
            doseMax = if (cis.isNullOrBlank()) {
                null
            } else {
                runCatching { store.ficheParCis(cis).doseMax }.getOrNull()
            }
        }

        AlertDialog(
            onDismissRequest = { boiteTraitement = null },
            title = { Text("Traitement à ${reglage.heure}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = quantite,
                        onValueChange = { quantite = it },
                        label = { Text("Quantité par prise") },
                        placeholder = { Text("ex. 1 comprimé") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = joursTexte,
                        onValueChange = { joursTexte = it.filter { c -> c.isDigit() }.take(3) },
                        label = { Text("Durée en jours") },
                        placeholder = { Text("vide = sans fin") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (!doseMax.isNullOrBlank()) {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(Modifier.padding(12.dp)) {
                                Text(
                                    "Ne pas dépasser",
                                    fontWeight = FontWeight.Bold,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                )
                                Text(
                                    doseMax.orEmpty(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                )
                                Text(
                                    "Phrase du RCP, recopiée telle quelle.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                )
                            }
                        }
                    }
                    Text(
                        "La notification affichera le nom, la quantité et le jour du traitement.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val pret = reglage.copy(
                        quantite = quantite,
                        jours = joursTexte.toIntOrNull() ?: 0,
                    )
                    boiteTraitement = null
                    demanderRappel(pret)
                }) { Text("Activer") }
            },
            dismissButton = {
                TextButton(onClick = { boiteTraitement = null }) { Text("Annuler") }
            },
        )
    }

    if (explicationNotif) {
        AlertDialog(
            onDismissRequest = { explicationNotif = false },
            title = { Text("Notifications désactivées") },
            text = {
                Text(
                    "Les rappels de prise ont besoin de l'autorisation d'envoyer des " +
                        "notifications. Tu peux l'activer dans les réglages Android.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    explicationNotif = false
                    val intention = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    runCatching { context.startActivity(intention) }
                }) { Text("Ouvrir les réglages") }
            },
            dismissButton = {
                TextButton(onClick = { explicationNotif = false }) { Text("Plus tard") }
            },
        )
    }

    // ---------------------------------------------------------- historique

    historiqueBoite?.let { boite ->
        AlertDialog(
            onDismissRequest = { historiqueBoite = null; historique = null },
            title = { Text("Historique · ${boite.denomination}") },
            text = {
                Column(Modifier.heightIn(max = 360.dp)) {
                    val liste = historique
                    when {
                        liste == null -> CircularProgressIndicator(
                            modifier = Modifier
                                .padding(24.dp)
                                .size(28.dp),
                        )

                        liste.isEmpty() -> Text("Aucune prise enregistrée.")

                        else -> LazyColumn(Modifier.heightIn(max = 320.dp)) {
                            items(liste, key = { it.id }) { prise ->
                                Row(
                                    Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        formaterMoment(prise.prisLe),
                                        modifier = Modifier.weight(1f),
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                    IconButton(
                                        onClick = { supprimerPrise(prise) },
                                        enabled = !historiqueEnCours,
                                    ) {
                                        Icon(
                                            Icons.Filled.Delete,
                                            contentDescription = "Supprimer cette prise",
                                            tint = MaterialTheme.colorScheme.error,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    historiqueBoite = null
                    historique = null
                }) { Text("Fermer") }
            },
        )
    }

    // ---------------------------------------------------------- ajout manuel

    if (dialogueManuel) {
        DialogueAjoutManuel(
            titre = "Ajouter un produit",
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
                        charger()
                        Toast.makeText(
                            context,
                            "Produit ajouté à ton armoire.",
                            Toast.LENGTH_SHORT,
                        ).show()
                    } catch (e: Exception) {
                        erreurAjout = e.message ?: "Ajout impossible."
                    } finally {
                        ajoutEnCours = false
                    }
                }
            },
        )
    }

    boiteHorsBase?.let { boite ->
        AlertDialog(
            onDismissRequest = { boiteHorsBase = null },
            title = { Text("Produit hors base médicament") },
            text = {
                Column {
                    Text(boite.denomination, style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Ce produit a été ajouté manuellement ou depuis Open Food Facts. " +
                            "Aucune fiche médicament n'est disponible.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { boiteHorsBase = null }) { Text("Fermer") }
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
    onJaiPris: () -> Unit,
    onHistorique: () -> Unit,
    onRappel: () -> Unit,
    onStock: () -> Unit,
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
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Box(
                    Modifier
                        .width(6.dp)
                        .height(64.dp)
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
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Comprimes.libelle(boite.comprimesRestants)?.let { stock ->
                            Text(
                                stock,
                                style = MaterialTheme.typography.bodyMedium,
                                color = couleurStock(boite.comprimesRestants),
                                fontWeight = if (Comprimes.estFaible(boite.comprimesRestants) ||
                                    Comprimes.estVide(boite.comprimesRestants)
                                ) FontWeight.Medium else FontWeight.Normal,
                            )
                        } ?: Text(
                            "Stock non suivi",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        TextButton(
                            onClick = onStock,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        ) {
                            Text(
                                if (boite.comprimesRestants == null) "Suivre" else "Corriger",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Badge(libelleStatut(boite.statut), fond, texte)
                        if (boite.cis.isNullOrBlank()) {
                            Badge(
                                "Hors BDPM",
                                MaterialTheme.colorScheme.surfaceVariant,
                                MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else if (!boite.surOrdonnance) {
                            Badge("Sans ordonnance", Semantique.VertFond, Semantique.VertTexte)
                        }
                    }
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    IconButton(onClick = onRappel) {
                        Icon(
                            if (boite.rappelActif) Icons.Filled.Notifications
                            else Icons.Outlined.Notifications,
                            contentDescription = if (boite.rappelActif) {
                                "Rappel actif, modifier"
                            } else {
                                "Programmer un rappel"
                            },
                            tint = if (boite.rappelActif) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (!boite.rappelHeure.isNullOrBlank()) {
                        Text(
                            boite.rappelHeure,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (boite.rappelActif) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            val derniere = formaterDernierePrise(boite.dernierePrise)
            if (derniere != null) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "$derniere · ${formaterPrisesSemaine(boite.prisesSemaine)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                FilledTonalButton(
                    onClick = onJaiPris,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("J'ai pris")
                }
                Spacer(Modifier.width(4.dp))
                TextButton(
                    onClick = onHistorique,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    Icon(Icons.Filled.History, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Historique")
                }
            }
        }
    }
}

/** "08:30" → (8, 30), avec repli à 08:00. */
private fun heureRappel(heure: String?): Pair<Int, Int> {
    val morceaux = heure?.split(":")
    val h = morceaux?.getOrNull(0)?.toIntOrNull() ?: 8
    val m = morceaux?.getOrNull(1)?.toIntOrNull() ?: 0
    return h.coerceIn(0, 23) to m.coerceIn(0, 59)
}
