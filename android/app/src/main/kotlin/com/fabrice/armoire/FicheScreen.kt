package com.fabrice.armoire

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.ParagraphStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.Locale

/** Écran 2 — fiche du médicament, texte RCP mis en forme. */
@Composable
fun FicheScreen(
    store: LocalStore,
    cis: String,
    codeScanne: String?,
    initial: Medicament?,
    onRetour: () -> Unit,
) {
    var medicament by remember(cis) { mutableStateOf(initial) }
    var chargement by remember(cis) { mutableStateOf(initial == null) }
    var erreur by remember(cis) { mutableStateOf<String?>(null) }
    var dialogue by remember { mutableStateOf(false) }
    var enregistrement by remember { mutableStateOf(false) }
    var erreurAjout by remember { mutableStateOf<String?>(null) }

    // Correction manuelle du stock de comprimés d'une boîte déjà enregistrée.
    var stockBoiteId by remember { mutableStateOf<Int?>(null) }
    var stockActuel by remember { mutableStateOf<Int?>(null) }
    var stockEnCours by remember { mutableStateOf(false) }
    var erreurStock by remember { mutableStateOf<String?>(null) }

    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }

    fun charger() {
        chargement = true
        erreur = null
        scope.launch {
            try {
                medicament = store.ficheParCis(cis)
            } catch (e: ArmoireException) {
                erreur = if (e.code == 404) {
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

    fun ouvrirNotice(url: String?) {
        if (url.isNullOrBlank()) {
            scope.launch { snackbar.showSnackbar("Aucune notice disponible.") }
            return
        }
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: ActivityNotFoundException) {
            scope.launch { snackbar.showSnackbar("Aucun navigateur trouvé.") }
        }
    }

    fun enregistrerPrise(boiteId: Int) {
        scope.launch {
            try {
                store.enregistrerPrise(boiteId, medicament?.cis)
                medicament = store.ficheParCis(cis)
                snackbar.showSnackbar("Prise enregistrée.")
            } catch (e: Exception) {
                snackbar.showSnackbar(e.message ?: "Enregistrement impossible.")
            }
        }
    }

    LaunchedEffect(cis) {
        if (initial == null) charger()
    }

    val med = medicament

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
        bottomBar = {
            if (med != null) {
                BarreActionsFiche(
                    noticeDisponible = !med.noticeUrl.isNullOrBlank(),
                    onNotice = { ouvrirNotice(med.noticeUrl) },
                    onAjouter = {
                        erreurAjout = null
                        dialogue = true
                    },
                )
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when {
                chargement -> LoadingBox("Chargement de la fiche…")
                erreur != null -> ErrorPanel(erreur!!, onRetry = { charger() })
                med != null -> ContenuFiche(
                    med = med,
                    onJaiPris = { enregistrerPrise(it) },
                    onCorrigerStock = { id ->
                        stockActuel = med.dansBibliotheque?.comprimesRestants
                        erreurStock = null
                        stockBoiteId = id
                    },
                )
            }
        }
    }

    if (dialogue && med != null) {
        val codeEffectif = codeScanne
            ?: med.presentations.firstOrNull()?.cip13
            ?: med.cis
        DialoguePeremption(
            enCours = enregistrement,
            erreur = erreurAjout,
            onAnnuler = { if (!enregistrement) dialogue = false },
            onValider = { peremption, total, restants ->
                enregistrement = true
                erreurAjout = null
                scope.launch {
                    try {
                        store.ajouterBoite(
                            code = codeEffectif,
                            peremption = peremption,
                            comprimesTotal = total,
                            comprimesRestants = restants,
                        )
                        medicament = store.ficheParCis(cis)
                        dialogue = false
                        val stock = Comprimes.libelle(restants)?.let { " · $it" }.orEmpty()
                        snackbar.showSnackbar(
                            "Boîte ajoutée · péremption ${formaterPeremption(peremption)}$stock"
                        )
                    } catch (e: ArmoireException) {
                        erreurAjout = e.message
                    } catch (e: Exception) {
                        erreurAjout = "Ajout impossible : ${e.message ?: "erreur inconnue"}"
                    } finally {
                        enregistrement = false
                    }
                }
            },
        )
    }

    // Correction du stock d'une boîte déjà présente dans l'armoire.
    stockBoiteId?.let { id ->
        DialogueStock(
            titre = "Comprimés restants",
            restantsActuels = stockActuel,
            enCours = stockEnCours,
            erreur = erreurStock,
            onAnnuler = { if (!stockEnCours) stockBoiteId = null },
            onValider = { restants ->
                stockEnCours = true
                erreurStock = null
                scope.launch {
                    try {
                        store.corrigerComprimes(id, restants)
                        medicament = store.ficheParCis(cis)
                        stockBoiteId = null
                        snackbar.showSnackbar("Stock corrigé.")
                    } catch (e: Exception) {
                        erreurStock = e.message ?: "Correction impossible."
                    } finally {
                        stockEnCours = false
                    }
                }
            },
        )
    }
}

// ---------------------------------------------------------------- contenu

@Composable
private fun ContenuFiche(
    med: Medicament,
    onJaiPris: (Int) -> Unit,
    onCorrigerStock: (Int) -> Unit,
) {
    val indications = med.indications?.takeIf { it.isNotBlank() }
    val posologie = med.posologie?.takeIf { it.isNotBlank() }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { EnTeteFiche(med) }

        if (!med.momentPrise.isNullOrBlank() || !med.doseMax.isNullOrBlank()) {
            item { CarteEnPratique(med.momentPrise, med.doseMax) }
        }

        med.dansBibliotheque?.let { deja ->
            item {
                BandeauDejaDansArmoire(
                    deja = deja,
                    onCorriger = deja.boiteId?.let { id ->
                        { onCorrigerStock(id) }
                    },
                )
            }
            deja.boiteId?.let { boiteId ->
                item {
                    FilledTonalButton(
                        onClick = { onJaiPris(boiteId) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(
                            Icons.Filled.Check,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("J'ai pris")
                    }
                    val derniere = formaterDernierePrise(deja.dernierePrise)
                    if (derniere != null) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "$derniere · ${formaterPrisesSemaine(deja.prisesSemaine)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        if (indications != null || !med.noticeClair.isNullOrBlank() || !med.classePharma.isNullOrBlank()) {
            item {
                CarteAQuoiCaSert(
                    classe = med.classePharma,
                    atc = med.atc,
                    notice = med.noticeClair,
                    indications = indications,
                )
            }
        }

        if (indications != null && posologie != null) {
            item {
                HorizontalDivider(
                    thickness = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                )
            }
        }

        if (posologie != null) {
            item {
                CarteSection(
                    titre = "Posologie",
                    icone = Icons.Filled.Schedule,
                    texte = posologie,
                )
            }
        }

        if (indications == null && posologie == null) {
            item { MessageFicheAbsente() }
        }

        if (med.composition.isNotEmpty()) {
            item {
                HorizontalDivider(
                    thickness = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                )
            }
            item { BlocComposition(med) }
        }

        if (med.presentations.isNotEmpty()) {
            item { BlocPresentations(med) }
        }
    }
}

@Composable
private fun EnTeteFiche(med: Medicament) {
    val dosage = med.composition.firstOrNull()?.dosage?.takeIf { it.isNotBlank() }
    val sousTitre = listOfNotNull(
        med.forme?.takeIf { it.isNotBlank() },
        dosage,
    ).joinToString(" · ")

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                med.denomination,
                fontSize = 22.sp,
                lineHeight = 28.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (sousTitre.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    sousTitre,
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            med.titulaire?.let { laboratoire ->
                Spacer(Modifier.height(4.dp))
                Text(
                    laboratoire,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (!med.conditionPrescription.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    med.conditionPrescription!!,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        BadgeOrdonnance(med.sansOrdonnance)
    }
}

@Composable
private fun BarreActionsFiche(
    noticeDisponible: Boolean,
    onNotice: () -> Unit,
    onAjouter: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 8.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedButton(
                onClick = onNotice,
                enabled = noticeDisponible,
                modifier = Modifier.weight(1f),
            ) {
                Text("Voir la notice", maxLines = 1)
            }
            Button(
                onClick = onAjouter,
                modifier = Modifier.weight(1f),
            ) {
                Icon(
                    Icons.Filled.Add,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    "Ajouter à mon armoire",
                    maxLines = 2,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/**
 * Carte « À quoi ça sert ».
 *
 * Ordre d'information : la classe pharmacologique en clair (issue de la rubrique
 * 5.1 du RCP), puis la notice patient en langage courant quand l'ANSM la publie,
 * puis les indications officielles du RCP. Rien n'est inventé ni reformulé :
 * si une source manque, le bloc disparaît.
 */
@Composable
private fun CarteAQuoiCaSert(
    classe: String?,
    atc: String?,
    notice: String?,
    indications: String?,
) {
    val classePropre = classe?.takeIf { it.isNotBlank() }
    val atcPropre = atc?.takeIf { it.isNotBlank() }
    val noticePropre = notice?.takeIf { it.isNotBlank() }
    val indicationsPropres = indications?.takeIf { it.isNotBlank() }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
    ) {
        Row(Modifier.height(IntrinsicSize.Min)) {
            Box(
                Modifier
                    .fillMaxHeight()
                    .width(4.dp)
                    .background(MaterialTheme.colorScheme.primary)
            )
            Column(
                Modifier.padding(start = 14.dp, end = 14.dp, top = 14.dp, bottom = 12.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Filled.Info,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("À quoi ça sert", style = MaterialTheme.typography.titleMedium)
                }
                Spacer(Modifier.height(10.dp))

                if (classePropre != null) {
                    EtiquetteClasse(classePropre, atcPropre)
                    Spacer(Modifier.height(10.dp))
                }

                if (noticePropre != null) {
                    val paragraphes = noticePropre.split("\n").filter { it.isNotBlank() }
                    paragraphes.forEachIndexed { index, p ->
                        Text(
                            p.trim(),
                            style = if (index == 0) MaterialTheme.typography.bodyLarge
                            else MaterialTheme.typography.bodyMedium,
                            lineHeight = if (index == 0) 24.sp else 22.sp,
                            color = if (index == 0) MaterialTheme.colorScheme.onSurface
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (index < paragraphes.lastIndex) Spacer(Modifier.height(8.dp))
                    }
                    if (indicationsPropres != null) {
                        Spacer(Modifier.height(12.dp))
                        Text(
                            "Indications officielles (RCP)",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(4.dp))
                    }
                }

                if (indicationsPropres != null) {
                    TexteRcp(indicationsPropres, "indications")
                }
            }
        }
    }
}

/** Étiquette de classe pharmacologique : « Antihistaminiques anti-H1 · R06AX27 ». */
@Composable
private fun EtiquetteClasse(classe: String, atc: String?) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
    ) {
        Text(
            text = if (atc.isNullOrBlank()) classe else "$classe · $atc",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
        )
    }
}

@Composable
private fun CarteSection(
    titre: String,
    icone: androidx.compose.ui.graphics.vector.ImageVector,
    texte: String,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
    ) {
        Row(Modifier.height(IntrinsicSize.Min)) {
            Box(
                Modifier
                    .fillMaxHeight()
                    .width(4.dp)
                    .background(MaterialTheme.colorScheme.primary)
            )
            Column(
                Modifier.padding(start = 14.dp, end = 14.dp, top = 14.dp, bottom = 10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        icone,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(titre, style = MaterialTheme.typography.titleMedium)
                }
                Spacer(Modifier.height(10.dp))
                TexteRcp(texte, titre)
            }
        }
    }
}

/**
 * Corps de rubrique : 15sp / interligne 23sp, puces et sous-titres,
 * replié à 8 lignes par défaut.
 */
@Composable
private fun TexteRcp(texte: String, titreSection: String) {
    val blocs = remember(texte) {
        formaterRcp(texte).ifEmpty { listOf(Bloc.Paragraphe(texte)) }
    }
    var ouvert by remember(texte) { mutableStateOf(texte.length <= 600) }
    var peutReduire by remember(texte) { mutableStateOf(false) }
    val contenu = remember(blocs, titreSection) {
        construireTexteRcp(blocs, titreSection)
    }

    Text(
        text = contenu,
        fontSize = 15.sp,
        lineHeight = 23.sp,
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = if (ouvert) Int.MAX_VALUE else 8,
        overflow = TextOverflow.Ellipsis,
        onTextLayout = { resultat ->
            if (!ouvert && resultat.hasVisualOverflow) peutReduire = true
        },
    )

    if (peutReduire) {
        TextButton(
            onClick = { ouvert = !ouvert },
            contentPadding = PaddingValues(horizontal = 0.dp, vertical = 4.dp),
        ) {
            Text(if (ouvert) "Réduire" else "Lire la suite")
        }
    }
}

private fun construireTexteRcp(blocs: List<Bloc>, titreSection: String): AnnotatedString =
    buildAnnotatedString {
        val affiches = blocs.filterNot { bloc ->
            bloc is Bloc.SousTitre &&
                bloc.texte.trim().equals(titreSection.trim(), ignoreCase = true)
        }
        affiches.forEachIndexed { index, bloc ->
            val precedent = affiches.getOrNull(index - 1)
            if (index > 0) {
                append(
                    when {
                        bloc is Bloc.SousTitre -> "\n\n"
                        precedent is Bloc.SousTitre -> "\n"
                        precedent is Bloc.Puce && bloc is Bloc.Puce -> "\n"
                        else -> "\n\n"
                    }
                )
            }
            when (bloc) {
                is Bloc.SousTitre -> withStyle(
                    SpanStyle(fontWeight = FontWeight.SemiBold)
                ) {
                    append(bloc.texte)
                }

                is Bloc.Paragraphe -> append(bloc.texte)

                is Bloc.Puce -> withStyle(
                    ParagraphStyle(
                        textIndent = TextIndent(firstLine = 8.sp, restLine = 22.sp)
                    )
                ) {
                    append("•  ")
                    append(bloc.texte)
                }
            }
        }
    }

@Composable
private fun CarteEnPratique(momentPrise: String?, doseMax: String?) {
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Filled.Lightbulb,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "En pratique",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    "d'après le RCP",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (!momentPrise.isNullOrBlank()) {
                Spacer(Modifier.height(10.dp))
                Text(
                    "Quand",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    momentPrise,
                    fontSize = 14.sp,
                    lineHeight = 21.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            if (!doseMax.isNullOrBlank()) {
                Spacer(Modifier.height(10.dp))
                Text(
                    "Ne pas dépasser",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.error,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    doseMax,
                    fontSize = 14.sp,
                    lineHeight = 21.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

@Composable
private fun BandeauDejaDansArmoire(
    deja: DansBibliotheque,
    onCorriger: (() -> Unit)? = null,
) {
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
            Column(Modifier.weight(1f)) {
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
                val stock = Comprimes.libelle(deja.comprimesRestants)
                if (stock != null) {
                    Text(
                        stock,
                        style = MaterialTheme.typography.bodyMedium,
                        color = couleurStock(deja.comprimesRestants),
                        fontWeight = if (Comprimes.estFaible(deja.comprimesRestants) ||
                            Comprimes.estVide(deja.comprimesRestants)
                        ) FontWeight.Medium else FontWeight.Normal,
                    )
                }
            }
            if (onCorriger != null && deja.boiteId != null) {
                TextButton(onClick = onCorriger) { Text("Corriger") }
            }
        }
    }
}

@Composable
private fun MessageFicheAbsente() {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.Top) {
            Icon(
                Icons.Filled.Info,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.width(10.dp))
            Column {
                Text(
                    "Fiche détaillée non publiée par l'ANSM",
                    style = MaterialTheme.typography.titleMedium,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "Les indications et la posologie ne figurent pas dans la base " +
                        "publique pour ce médicament. La notice officielle reste " +
                        "accessible en bas de l'écran.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun BlocComposition(med: Medicament) {
    Column(Modifier.fillMaxWidth()) {
        Text("Composition", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(6.dp))
        med.composition.forEach { composant ->
            val ligne = listOfNotNull(
                composant.substance,
                composant.dosage,
            ).joinToString(" — ")
            if (ligne.isNotBlank()) {
                Text(
                    "•  $ligne",
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 2.dp),
                )
            }
        }
    }
}

@Composable
private fun BlocPresentations(med: Medicament) {
    Column(Modifier.fillMaxWidth()) {
        Text("Présentations", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(6.dp))
        med.presentations.forEach { presentation ->
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 3.dp),
            ) {
                Row(
                    Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            presentation.libelle ?: "Présentation",
                            fontSize = 14.sp,
                            lineHeight = 20.sp,
                        )
                        if (!presentation.cip13.isNullOrBlank()) {
                            Text(
                                "CIP13 ${presentation.cip13}",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    presentation.prix?.let { prix ->
                        Text(
                            String.format(Locale.FRANCE, "%.2f €", prix),
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- dialogue

/**
 * Sélecteur mois / année (deux menus), au lieu d'un DatePicker qui imposerait
 * un jour inutile pour une péremption de boîte.
 */
@Composable
private fun DialoguePeremption(
    enCours: Boolean,
    erreur: String?,
    onAnnuler: () -> Unit,
    onValider: (peremption: String, total: Int?, restants: Int?) -> Unit,
) {
    val calendrier = remember { Calendar.getInstance() }
    var mois by remember { mutableIntStateOf(calendrier.get(Calendar.MONTH) + 1) }
    var annee by remember { mutableIntStateOf(calendrier.get(Calendar.YEAR) + 2) }
    var menuMois by remember { mutableStateOf(false) }
    var menuAnnee by remember { mutableStateOf(false) }
    // Stock facultatif : vide = non suivi, jamais 0 par défaut.
    var saisieComprimes by remember { mutableStateOf("") }
    var nonOuverte by remember { mutableStateOf(false) }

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
            Column(Modifier.verticalScroll(rememberScrollState())) {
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
                Spacer(Modifier.height(16.dp))
                Text("Comprimés (facultatif)", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Indique le nombre de comprimés pour suivre le stock. " +
                        "Laisse vide si tu ne le connais pas.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = saisieComprimes,
                    onValueChange = { saisieComprimes = Comprimes.filtrerSaisie(it) },
                    label = {
                        Text(
                            if (nonOuverte) "Nombre de comprimés dans la boîte"
                            else "Nombre de comprimés restants"
                        )
                    },
                    singleLine = true,
                    enabled = !enCours,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = nonOuverte,
                        onCheckedChange = { nonOuverte = it },
                        enabled = !enCours,
                    )
                    Text("Boîte non ouverte (pleine)", style = MaterialTheme.typography.bodyMedium)
                }
                if (saisieComprimes.isNotEmpty()) {
                    TextButton(
                        onClick = { saisieComprimes = "" },
                        enabled = !enCours,
                    ) { Text("Ignorer le stock") }
                }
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
                onClick = {
                    val comprimes = Comprimes.depuisSaisie(saisieComprimes)
                    onValider(
                        peremption,
                        if (nonOuverte) comprimes else null,
                        comprimes,
                    )
                },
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
