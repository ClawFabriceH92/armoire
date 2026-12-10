package com.fabrice.armoire

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.KeyboardOptions
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalDate

/** Une ligne proposée, éditable avant création. */
private class LigneRevue(
    nom: String,
    quantite: String?,
    moments: List<String>,
    jours: Int?,
) {
    var nom by mutableStateOf(nom)
    var quantite by mutableStateOf(quantite.orEmpty())
    var heures by mutableStateOf(moments.joinToString(", "))
    var jours by mutableStateOf(jours?.toString().orEmpty())
    var inclure by mutableStateOf(true)
    var correspondance by mutableStateOf<String?>(null)
    var cis by mutableStateOf<String?>(null)
    // La correspondance BDPM n'est utilisée que si l'utilisateur la valide :
    // une ressemblance de nom ne doit pas renommer un médicament à sa place.
    var utiliserCorrespondance by mutableStateOf(false)
}

/**
 * Ordonnance : photo ou galerie, lecture OCR sur le téléphone, proposition de
 * lignes de traitement, puis création des boîtes et des rappels.
 *
 * Aucune donnée ne sort de l'appareil. L'écran de revue est obligatoire :
 * l'OCR se trompe, et un rappel créé sur une lecture fausse serait pire que
 * pas de rappel du tout.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OrdonnanceScreen(
    store: LocalStore,
    onRetour: () -> Unit,
    onTermine: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var ocrEnCours by remember { mutableStateOf(false) }
    var texte by remember { mutableStateOf<String?>(null) }
    var erreur by remember { mutableStateOf<String?>(null) }
    var creation by remember { mutableStateOf(false) }
    var photoEnAttente by remember { mutableStateOf<File?>(null) }
    var montrerTexte by remember { mutableStateOf(false) }

    val lignes = remember { mutableStateListOf<LigneRevue>() }

    fun revoir(texteReconnu: String) {
        texte = texteReconnu
        lignes.clear()
        OrdonnanceParser.analyser(texteReconnu).forEach { l ->
            lignes.add(LigneRevue(l.nom, l.quantite, l.moments, l.jours))
        }
    }

    fun lancerOcr(fichier: File) {
        ocrEnCours = true
        erreur = null
        scope.launch {
            try {
                revoir(OcrBoite.reconnaitreFichier(fichier))
            } catch (e: Exception) {
                erreur = "Lecture impossible : ${e.message ?: "erreur inconnue"}"
            } finally {
                ocrEnCours = false
                // La photo d'ordonnance est une donnée de santé : on ne la
                // conserve pas une fois le texte reconnu.
                runCatching { fichier.delete() }
            }
        }
    }

    // Résolution des correspondances BDPM, une fois le texte reconnu.
    LaunchedEffect(texte) {
        if (texte == null) return@LaunchedEffect
        lignes.forEach { l ->
            val trouve = runCatching { store.rechercherParTexte(l.nom, 1).firstOrNull() }.getOrNull()
            l.correspondance = trouve?.denomination
            l.cis = trouve?.cis
        }
    }

    val galerie = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri != null) {
            ocrEnCours = true
            scope.launch {
                try {
                    revoir(OcrBoite.reconnaitreUri(context, uri))
                } catch (e: Exception) {
                    erreur = "Lecture impossible : ${e.message ?: "erreur inconnue"}"
                } finally {
                    ocrEnCours = false
                }
            }
        }
    }

    val appareilPhoto = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { reussi ->
        val fichier = photoEnAttente
        if (reussi && fichier != null) lancerOcr(fichier)
    }

    fun prendrePhoto() {
        val dossier = File(context.filesDir, "ordonnances").apply { mkdirs() }
        val fichier = File(dossier, "ordonnance-${System.currentTimeMillis()}.jpg")
        photoEnAttente = fichier
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", fichier)
        appareilPhoto.launch(uri)
    }

    val permissionNotifications = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { accordee ->
        // On crée les boîtes dans tous les cas (l'utilisateur l'a demandé),
        // mais un refus doit être dit : sinon les rappels seraient muets.
        creer(lignes, store, context, scope, onTermine) { creation = it }
        if (!accordee) {
            Toast.makeText(
                context,
                "Traitements créés, mais les notifications sont refusées : " +
                    "les rappels ne s'afficheront pas.",
                Toast.LENGTH_LONG,
            ).show()
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 8.dp, end = 16.dp, top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onRetour) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Retour")
            }
            Column {
                Text("Ordonnance", style = MaterialTheme.typography.headlineSmall)
                Text(
                    "Lecture sur le téléphone, rien n'est envoyé",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(8.dp))

        if (ocrEnCours) {
            Column(
                Modifier.fillMaxWidth().padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                CircularProgressIndicator()
                Spacer(Modifier.height(12.dp))
                Text("Lecture de l'ordonnance…")
            }
        } else if (texte == null) {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedButton(onClick = { prendrePhoto() }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.PhotoCamera, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Prendre en photo")
                }
                OutlinedButton(
                    onClick = {
                        galerie.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Filled.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Choisir une image")
                }
                erreur?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                }
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(14.dp)) {
                        Text("Ce que la lecture sait faire", fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Le texte imprimé est reconnu. Une ordonnance manuscrite ne donnera " +
                                "presque rien : dans ce cas, ajoute le traitement à la main depuis " +
                                "l'armoire. Aucune quantité n'est inventée, tout est relu avant création.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        } else if (lignes.isEmpty()) {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    "Aucun médicament reconnu. Essaie une photo plus droite, ou ajoute le " +
                        "traitement à la main.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                TextButton(onClick = { texte = null }) { Text("Reprendre une photo") }
                if (!texte.isNullOrBlank()) {
                    TextButton(onClick = { montrerTexte = !montrerTexte }) {
                        Text(if (montrerTexte) "Masquer le texte reconnu" else "Voir le texte reconnu")
                    }
                    if (montrerTexte) {
                        Text(texte.orEmpty(), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        } else {
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item {
                    Text(
                        "Vérifie chaque ligne. L'OCR peut se tromper sur un nom ou une dose.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                itemsIndexed(lignes) { index, ligne ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(
                                    checked = ligne.inclure,
                                    onCheckedChange = { ligne.inclure = it },
                                )
                                OutlinedTextField(
                                    value = ligne.nom,
                                    onValueChange = { ligne.nom = it },
                                    label = { Text("Médicament") },
                                    modifier = Modifier.weight(1f),
                                    singleLine = true,
                                )
                            }
                            if (!ligne.correspondance.isNullOrBlank()) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        "Proposition : ${ligne.correspondance}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.weight(1f),
                                    )
                                    TextButton(onClick = {
                                        ligne.utiliserCorrespondance = !ligne.utiliserCorrespondance
                                    }) {
                                        Text(
                                            if (ligne.utiliserCorrespondance) "Retirer" else "Utiliser",
                                            style = MaterialTheme.typography.labelSmall,
                                        )
                                    }
                                }
                            } else {
                                Text(
                                    "Aucune correspondance dans la base : enregistré par son nom.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = ligne.quantite,
                                    onValueChange = { ligne.quantite = it },
                                    label = { Text("Quantité") },
                                    placeholder = { Text("1 comprimé") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f),
                                )
                                OutlinedTextField(
                                    value = ligne.jours,
                                    onValueChange = { v -> ligne.jours = v.filter { it.isDigit() }.take(3) },
                                    label = { Text("Jours") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    modifier = Modifier.width(96.dp),
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            OutlinedTextField(
                                value = ligne.heures,
                                onValueChange = { ligne.heures = it },
                                label = { Text("Heures des prises") },
                                placeholder = { Text("08:00, 12:00, 19:00") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            if (ligne.jours.isBlank()) {
                                Text(
                                    "Durée vide : le rappel continue jusqu'à ce que tu le coupes.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
                item {
                    val aCreer = lignes.count { it.inclure }
                    Button(
                        onClick = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                ContextCompat.checkSelfPermission(
                                    context,
                                    Manifest.permission.POST_NOTIFICATIONS,
                                ) != PackageManager.PERMISSION_GRANTED
                            ) {
                                permissionNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                creer(lignes, store, context, scope, onTermine) { creation = it }
                            }
                        },
                        enabled = aCreer > 0 && !creation,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(if (creation) "Création…" else "Créer $aCreer traitement${if (aCreer > 1) "s" else ""}")
                    }
                    TextButton(onClick = { texte = null }, modifier = Modifier.fillMaxWidth()) {
                        Text("Reprendre une photo")
                    }
                }
            }
        }
    }
}

/** Crée les boîtes et les rappels retenus. */
private fun creer(
    lignes: List<LigneRevue>,
    store: LocalStore,
    context: android.content.Context,
    scope: kotlinx.coroutines.CoroutineScope,
    onTermine: () -> Unit,
    creation: (Boolean) -> Unit,
) {
    val retenues = lignes.filter { it.inclure && it.nom.isNotBlank() }
    if (retenues.isEmpty()) return
    creation(true)
    scope.launch {
        try {
            val debut = LocalDate.now().toString()
            retenues.forEach { ligne ->
                val ajout = store.ajouterBoiteOrdonnance(
                    cis = if (ligne.utiliserCorrespondance) ligne.cis else null,
                    libelle = if (ligne.utiliserCorrespondance) {
                        ligne.correspondance ?: ligne.nom
                    } else {
                        ligne.nom
                    },
                    note = "Ajouté depuis une ordonnance",
                )
                val heures = ligne.heures.split(",", " ")
                    .map { it.trim() }
                    .filter { Regex("^\\d{1,2}:\\d{2}$").matches(it) }
                    .distinct()
                    .sorted()
                if (heures.isNotEmpty()) {
                    val quantite = ligne.quantite.trim().ifBlank { null }
                    val jours = ligne.jours.toIntOrNull() ?: 0
                    store.mettreAJourRappel(
                        ajout.id, heures.first(), true, quantite, jours, debut, heures,
                    )
                    Rappels.creerCanal(context)
                    Rappels.programmerProchain(
                        context,
                        ajout.id,
                        heures.first(),
                        ligne.nom,
                        // Le CIS réellement stocké, pas la correspondance
                        // proposée : sinon le journal de prises référence un
                        // médicament que la boîte ne porte pas.
                        ajout.cis,
                        quantite,
                        jours,
                        debut,
                        heures,
                    )
                }
            }
            Toast.makeText(
                context,
                "${retenues.size} traitement${if (retenues.size > 1) "s" else ""} ajouté" +
                    "${if (retenues.size > 1) "s" else ""} à l'armoire.",
                Toast.LENGTH_LONG,
            ).show()
            onTermine()
        } catch (e: Exception) {
            Toast.makeText(context, e.message ?: "Création impossible.", Toast.LENGTH_LONG).show()
        } finally {
            creation(false)
        }
    }
}
