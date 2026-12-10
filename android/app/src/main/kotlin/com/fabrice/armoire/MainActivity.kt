package com.fabrice.armoire

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ArmoireTheme {
                ArmoireRoot()
            }
        }
    }
}

@Composable
private fun ArmoireRoot() {
    val context = LocalContext.current
    val app = context.applicationContext as ArmoireApp
    val store = app.store
    val scope = rememberCoroutineScope()

    // Préparation de la base embarquée (copie de l'asset au premier lancement).
    var preparee by remember { mutableStateOf(false) }
    var erreurPreparation by remember { mutableStateOf<String?>(null) }
    var tentative by remember { mutableIntStateOf(0) }

    LaunchedEffect(tentative) {
        preparee = false
        erreurPreparation = null
        try {
            store.initialiser()
            preparee = true
        } catch (e: Exception) {
            erreurPreparation = e.message ?: "La base de données n'a pas pu être ouverte."
        }
    }

    if (!preparee) {
        Column(
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(24.dp),
        ) {
            if (erreurPreparation == null) {
                LoadingBox("Préparation de la base…")
            } else {
                ErrorPanel(
                    "Impossible de préparer la base embarquée.\n$erreurPreparation",
                    onRetry = { tentative++ },
                )
            }
        }
        return
    }

    // Première ouverture : onglet Scanner.
    var onglet by rememberSaveable { mutableIntStateOf(0) }
    var ordonnanceOuverte by remember { mutableStateOf(false) }
    var ficheCis by rememberSaveable { mutableStateOf<String?>(null) }
    var ficheCode by rememberSaveable { mutableStateOf<String?>(null) }
    var ficheInitiale by remember { mutableStateOf<Medicament?>(null) }
    var codeHorsBase by rememberSaveable { mutableStateOf<String?>(null) }
    var texteOcr by rememberSaveable { mutableStateOf<String?>(null) }

    var miseAJour by remember { mutableStateOf<UpdateChecker.UpdateInfo?>(null) }
    var telechargement by remember { mutableStateOf(false) }
    var baseMiseAJour by remember { mutableStateOf<Int?>(null) }

    // Vérification silencieuse au démarrage.
    LaunchedEffect(Unit) {
        val info = UpdateChecker.latestOrNull()
        if (info?.isNewer == true) miseAJour = info
    }

    // Base médicaments : vérifiée au plus une fois par 24 h, téléchargée et
    // installée en arrière-plan. Jamais bloquant : en cas d'échec, silence et
    // nouvelle tentative au prochain lancement après le délai.
    LaunchedEffect(Unit) {
        val nombre = runCatching { MajBase.verifierAuLancement(context, store) }.getOrNull()
        if (nombre != null && nombre > 0) baseMiseAJour = nombre
    }

    val installer: (UpdateChecker.UpdateInfo) -> Unit = { info ->
        if (!telechargement) {
            telechargement = true
            scope.launch {
                try {
                    UpdateChecker.installerMiseAJour(context, info)
                } catch (e: Exception) {
                    Toast.makeText(
                        context,
                        "Mise à jour impossible : ${e.message ?: "téléchargement refusé"}",
                        Toast.LENGTH_LONG,
                    ).show()
                } finally {
                    telechargement = false
                }
            }
        }
    }

    val cisOuvert = ficheCis
    if (cisOuvert != null) {
        FicheScreen(
            store = store,
            cis = cisOuvert,
            codeScanne = ficheCode,
            initial = ficheInitiale,
            onRetour = {
                ficheCis = null
                ficheCode = null
                ficheInitiale = null
            },
        )
        return
    }

    val produitOuvert = codeHorsBase
    if (produitOuvert != null) {
        ProduitScreen(
            store = store,
            code = produitOuvert,
            onRetour = { codeHorsBase = null },
            onAjoute = {
                codeHorsBase = null
                onglet = 2
            },
        )
        return
    }

    if (ordonnanceOuverte) {
        OrdonnanceScreen(
            store = store,
            onRetour = { ordonnanceOuverte = false },
            onTermine = {
                ordonnanceOuverte = false
                onglet = 2
            },
        )
        return
    }

    val texteReconnu = texteOcr
    if (texteReconnu != null) {
        CorrespondancesScreen(
            store = store,
            texte = texteReconnu,
            onRetour = { texteOcr = null },
            onOuvrirFiche = { cis ->
                texteOcr = null
                ficheInitiale = null
                ficheCode = null
                ficheCis = cis
            },
            onAjouter = {
                texteOcr = null
                onglet = 2
            },
        )
        return
    }

    Scaffold(
        topBar = {
            Column(Modifier.fillMaxWidth()) {
                BarreApplication()
                miseAJour?.let { info ->
                    BandeauMiseAJour(
                        info = info,
                        enCours = telechargement,
                        onClick = { installer(info) },
                        onFermer = {
                            if (!telechargement) miseAJour = null
                        },
                    )
                }
                baseMiseAJour?.let { nombre ->
                    BandeauBase(
                        medicaments = nombre,
                        onFermer = { baseMiseAJour = null },
                    )
                }
            }
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = onglet == 0,
                    onClick = { onglet = 0 },
                    icon = { Icon(Icons.Filled.QrCodeScanner, contentDescription = null) },
                    label = { Text("Scanner") },
                )
                NavigationBarItem(
                    selected = onglet == 1,
                    onClick = { onglet = 1 },
                    icon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    label = { Text("Recherche") },
                )
                NavigationBarItem(
                    selected = onglet == 2,
                    onClick = { onglet = 2 },
                    icon = { Icon(Icons.Filled.Inventory2, contentDescription = null) },
                    label = { Text("Armoire") },
                )
                NavigationBarItem(
                    selected = onglet == 3,
                    onClick = { onglet = 3 },
                    icon = { Icon(Icons.Filled.Settings, contentDescription = null) },
                    label = { Text("Réglages") },
                )
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            when (onglet) {
                0 -> ScanScreen(
                    store = store,
                    onTrouve = { medicament, code ->
                        ficheInitiale = medicament
                        ficheCis = medicament.cis
                        ficheCode = code
                    },
                    onNonMedicament = { code -> codeHorsBase = code },
                    onTexteReconnu = { texte -> texteOcr = texte },
                )

                1 -> SearchScreen(
                    store = store,
                    onOuvrirFiche = { cis ->
                        ficheInitiale = null
                        ficheCode = null
                        ficheCis = cis
                    },
                )

                2 -> LibraryScreen(
                    store = store,
                    onOuvrirFiche = { cis, code ->
                        ficheInitiale = null
                        ficheCode = code
                        ficheCis = cis
                    },
                    onAllerScanner = { onglet = 0 },
                    onOuvrirOrdonnance = { ordonnanceOuverte = true },
                )

                else -> SettingsScreen(store)
            }
        }
    }
}

@Composable
private fun BarreApplication() {
    Surface(
        color = MaterialTheme.colorScheme.background,
        shadowElevation = 2.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 10.dp),
        ) {
            Text(
                "Armoire",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                "Médicaments · ordonnance · rappels",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * Retour discret après une mise à jour automatique de la base : il s'efface
 * seul au bout de quelques secondes et ne bloque aucune action.
 */
@Composable
private fun BandeauBase(medicaments: Int, onFermer: () -> Unit) {
    LaunchedEffect(Unit) {
        delay(8000)
        onFermer()
    }
    Surface(color = MaterialTheme.colorScheme.secondaryContainer) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Filled.CheckCircle,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            Spacer(Modifier.width(12.dp))
            Text(
                "Base médicaments mise à jour (" +
                    "$medicaments médicament${if (medicaments > 1) "s" else ""})",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onFermer) {
                Icon(
                    Icons.Filled.Close,
                    contentDescription = "Fermer",
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
        }
    }
}

@Composable
private fun BandeauMiseAJour(
    info: UpdateChecker.UpdateInfo,
    enCours: Boolean,
    onClick: () -> Unit,
    onFermer: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        onClick = onClick,
        enabled = !enCours,
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (enCours) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.dp,
                )
            } else {
                Icon(
                    Icons.Filled.SystemUpdate,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    if (enCours) {
                        "Téléchargement de la mise à jour…"
                    } else {
                        "Version ${info.tag} disponible — Mettre à jour"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                if (!enCours) {
                    Text(
                        "Version installée : ${BuildConfig.VERSION_NAME}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
            IconButton(onClick = onFermer, enabled = !enCours) {
                Icon(
                    Icons.Filled.Close,
                    contentDescription = "Masquer",
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
        }
    }
}
