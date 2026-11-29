package com.fabrice.armoire

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.json.JSONException
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/** Écran 2 — fiche du médicament, avec ajout daté à l'armoire. */
@Composable
fun FicheScreen(
    api: ArmoireApi,
    cis: String,
    codeScanne: String?,
    initial: Medicament?,
    onRetour: () -> Unit,
) {
    var medicament by remember(cis) { mutableStateOf(initial) }
    var chargement by remember(cis) { mutableStateOf(initial == null) }
    var erreur by remember(cis) { mutableStateOf<String?>(null) }
    var depuisCache by remember(cis) { mutableStateOf(false) }
    var dialogue by remember { mutableStateOf(false) }
    var enregistrement by remember { mutableStateOf(false) }
    var erreurAjout by remember { mutableStateOf<String?>(null) }

    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }

    fun charger() {
        chargement = true
        erreur = null
        scope.launch {
            try {
                val resultat = api.medicament(cis)
                medicament = resultat.medicament
                depuisCache = resultat.depuisCache
            } catch (e: ApiException) {
                erreur = if (e.status == 404) {
                    "Ce médicament est absent de la base."
                } else {
                    e.message
                }
            } catch (e: Exception) {
                erreur = "Chargement impossible : ${e.message ?: "erreur inconnue"}"
            } finally {
                chargement = false
            }
        }
    }

    LaunchedEffect(cis) {
        if (initial == null) charger()
    }

    @OptIn(ExperimentalMaterial3Api::class)
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Fiche médicament") },
                navigationIcon = {
                    IconButton(onClick = onRetour) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Retour")
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when {
                chargement -> LoadingBox("Chargement de la fiche…")
                erreur != null -> ErrorPanel(erreur!!, onRetry = { charger() })
                medicament != null -> {
                    val med = medicament!!
                    val codeEffectif = codeScanne
                        ?: med.presentations.firstOrNull()?.cip13
                        ?: med.cis

                    LazyColumn(
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp),
                        verticalArrangement = Arrangement.spacedBy(0.dp),
                    ) {
                        item {
                            Text(
                                med.denomination,
                                style = MaterialTheme.typography.headlineSmall,
                                modifier = Modifier.padding(top = 8.dp),
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                listOfNotNull(med.forme, med.voie)
                                    .filter { it.isNotBlank() }
                                    .joinToString(" · "),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(12.dp))
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                BadgeOrdonnance(med.sansOrdonnance)
                                if (!med.conditionPrescription.isNullOrBlank()) {
                                    Badge(
                                        med.conditionPrescription!!,
                                        Semantique.BleuFond,
                                        Semantique.BleuTexte,
                                    )
                                }
                                if (!med.surveillance.isNullOrBlank() &&
                                    med.surveillance != "Non"
                                ) {
                                    Badge(
                                        "Surveillance : ${med.surveillance}",
                                        Semantique.OrangeFond,
                                        Semantique.OrangeTexte,
                                    )
                                }
                            }
                            if (depuisCache) {
                                Spacer(Modifier.height(10.dp))
                                Text(
                                    "Hors ligne — fiche lue depuis le cache du téléphone.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                        med.dansBibliotheque?.let { deja ->
                            item {
                                Spacer(Modifier.height(14.dp))
                                Surface(
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(
                                        Modifier.padding(14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Icon(
                                            Icons.Filled.CheckCircle,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                        )
                                        Spacer(Modifier.width(10.dp))
                                        Column {
                                            Text(
                                                "Déjà dans ton armoire · péremption " +
                                                    formaterPeremption(deja.peremption),
                                                style = MaterialTheme.typography.bodyLarge,
                                                fontWeight = FontWeight.Medium,
                                            )
                                            Text(
                                                if (deja.quantite > 1) {
                                                    "${deja.quantite} boîtes enregistrées"
                                                } else {
                                                    "1 boîte enregistrée"
                                                },
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        item {
                            Spacer(Modifier.height(16.dp))
                            Button(
                                onClick = {
                                    erreurAjout = null
                                    dialogue = true
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(Icons.Filled.Add, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text("Ajouter à mon armoire")
                            }
                            Spacer(Modifier.height(8.dp))
                            OutlinedButton(
                                onClick = {
                                    val url = med.noticeUrl
                                    if (url.isNullOrBlank()) {
                                        scope.launch {
                                            snackbar.showSnackbar("Aucune notice disponible.")
                                        }
                                    } else {
                                        try {
                                            context.startActivity(
                                                Intent(Intent.ACTION_VIEW, Uri.parse(url))
                                            )
                                        } catch (e: ActivityNotFoundException) {
                                            scope.launch {
                                                snackbar.showSnackbar("Aucun navigateur trouvé.")
                                            }
                                        }
                                    }
                                },
                                enabled = !med.noticeUrl.isNullOrBlank(),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(Icons.Filled.OpenInNew, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text("Voir la notice")
                            }
                        }

                        if (!med.ficheDisponible) {
                            item {
                                Spacer(Modifier.height(12.dp))
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(
                                        Modifier.padding(14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Icon(
                                            Icons.Filled.Info,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        Spacer(Modifier.width(10.dp))
                                        Text(
                                            "La fiche détaillée (indications, posologie) n'est pas " +
                                                "encore disponible pour ce médicament. La notice " +
                                                "officielle reste accessible ci-dessus.",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }

                        med.indications?.let { texte ->
                            item {
                                SectionTitre("Indications")
                                Text(texte, style = MaterialTheme.typography.bodyLarge)
                            }
                        }

                        med.posologie?.let { texte ->
                            item {
                                SectionTitre("Posologie")
                                Text(texte, style = MaterialTheme.typography.bodyLarge)
                            }
                        }

                        if (med.composition.isNotEmpty()) {
                            item {
                                SectionTitre("Composition")
                                med.composition.forEach { c ->
                                    val ligne = listOfNotNull(
                                        c.substance,
                                        c.dosage,
                                    ).joinToString(" — ")
                                    if (ligne.isNotBlank()) {
                                        Text(
                                            "• $ligne",
                                            style = MaterialTheme.typography.bodyMedium,
                                            modifier = Modifier.padding(vertical = 2.dp),
                                        )
                                    }
                                }
                            }
                        }

                        if (med.presentations.isNotEmpty()) {
                            item {
                                SectionTitre("Présentations")
                                med.presentations.forEach { p ->
                                    Card(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 4.dp),
                                    ) {
                                        Row(
                                            Modifier.padding(12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Column(Modifier.weight(1f)) {
                                                Text(
                                                    p.libelle ?: "Présentation",
                                                    style = MaterialTheme.typography.bodyMedium,
                                                )
                                                if (!p.cip13.isNullOrBlank()) {
                                                    Text(
                                                        "CIP13 ${p.cip13}",
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    )
                                                }
                                            }
                                            p.prix?.let {
                                                Text(
                                                    String.format(Locale.FRANCE, "%.2f €", it),
                                                    style = MaterialTheme.typography.titleMedium,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        med.titulaire?.let { titulaire ->
                            item {
                                Spacer(Modifier.height(20.dp))
                                Text(
                                    "Titulaire : $titulaire",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    if (dialogue) {
                        DialoguePeremption(
                            enCours = enregistrement,
                            erreur = erreurAjout,
                            onAnnuler = { if (!enregistrement) dialogue = false },
                            onValider = { peremption ->
                                enregistrement = true
                                erreurAjout = null
                                scope.launch {
                                    try {
                                        api.ajouterBoite(codeEffectif, peremption)
                                        medicament = med.copy(
                                            dansBibliotheque = DansBibliotheque(1, peremption)
                                        )
                                        dialogue = false
                                        snackbar.showSnackbar(
                                            "Boîte ajoutée · péremption ${formaterPeremption(peremption)}"
                                        )
                                    } catch (e: ApiException) {
                                        erreurAjout = e.message
                                    } catch (e: JSONException) {
                                        erreurAjout = "Réponse du serveur illisible."
                                    } catch (e: Exception) {
                                        erreurAjout = "Ajout impossible : ${e.message ?: "erreur inconnue"}"
                                    } finally {
                                        enregistrement = false
                                    }
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}

/**
 * Sélecteur mois / année (deux menus), au lieu d'un DatePicker qui imposerait
 * un jour inutile pour une péremption de boîte.
 */
@Composable
private fun DialoguePeremption(
    enCours: Boolean,
    erreur: String?,
    onAnnuler: () -> Unit,
    onValider: (String) -> Unit,
) {
    val calendrier = remember { Calendar.getInstance() }
    var mois by remember { mutableIntStateOf(calendrier.get(Calendar.MONTH) + 1) }
    var annee by remember { mutableIntStateOf(calendrier.get(Calendar.YEAR) + 2) }
    var menuMois by remember { mutableStateOf(false) }
    var menuAnnee by remember { mutableStateOf(false) }

    val nomsMois = listOf(
        "Janvier", "Février", "Mars", "Avril", "Mai", "Juin",
        "Juillet", "Août", "Septembre", "Octobre", "Novembre", "Décembre",
    )
    val anneeCourante = calendrier.get(Calendar.YEAR)
    val annees = (anneeCourante..anneeCourante + 10).toList()
    val peremption = String.format(Locale.US, "%04d-%02d", annee, mois)

    AlertDialog(
        onDismissRequest = { if (!enCours) onAnnuler() },
        title = { Text("Date de péremption") },
        text = {
            Column {
                Text(
                    "Choisis le mois et l'année indiqués sur la boîte.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(16.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Box(Modifier.weight(1f)) {
                        OutlinedButton(
                            onClick = { menuMois = true },
                            enabled = !enCours,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(nomsMois[mois - 1], modifier = Modifier.weight(1f))
                            Icon(Icons.Filled.ArrowDropDown, contentDescription = null)
                        }
                        DropdownMenu(expanded = menuMois, onDismissRequest = { menuMois = false }) {
                            nomsMois.forEachIndexed { index, nom ->
                                DropdownMenuItem(
                                    text = { Text(nom) },
                                    onClick = {
                                        mois = index + 1
                                        menuMois = false
                                    },
                                )
                            }
                        }
                    }
                    Box(Modifier.weight(0.7f)) {
                        OutlinedButton(
                            onClick = { menuAnnee = true },
                            enabled = !enCours,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(annee.toString(), modifier = Modifier.weight(1f))
                            Icon(Icons.Filled.ArrowDropDown, contentDescription = null)
                        }
                        DropdownMenu(expanded = menuAnnee, onDismissRequest = { menuAnnee = false }) {
                            annees.forEach { an ->
                                DropdownMenuItem(
                                    text = { Text(an.toString()) },
                                    onClick = {
                                        annee = an
                                        menuAnnee = false
                                    },
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                Text(
                    "Péremption retenue : ${formaterPeremption(peremption)}",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                if (erreur != null) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        erreur,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onValider(peremption) },
                enabled = !enCours,
            ) {
                if (enCours) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                    )
                    Spacer(Modifier.width(8.dp))
                }
                Text(if (enCours) "Ajout…" else "Ajouter")
            }
        },
        dismissButton = {
            TextButton(onClick = onAnnuler, enabled = !enCours) { Text("Annuler") }
        },
    )
}
