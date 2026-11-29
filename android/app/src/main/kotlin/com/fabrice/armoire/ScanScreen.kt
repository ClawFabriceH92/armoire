package com.fabrice.armoire

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.min

/** Écran 1 — scan caméra plein cadre (EAN-13 / EAN-8 / CODE-128). */
@Composable
fun ScanScreen(
    store: LocalStore,
    onTrouve: (Medicament, String) -> Unit,
    onNonMedicament: (String) -> Unit,
    onTexteReconnu: (String) -> Unit,
) {
    val context = LocalContext.current
    var permission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val lanceurPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { accordee -> permission = accordee }

    LaunchedEffect(Unit) {
        if (!permission) lanceurPermission.launch(Manifest.permission.CAMERA)
    }

    var chargement by remember { mutableStateOf(false) }
    var erreur by remember { mutableStateOf<String?>(null) }
    var ocrEnCours by remember { mutableStateOf(false) }
    var erreurOcr by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    fun lancerOcr(source: suspend () -> String) {
        if (ocrEnCours) return
        ocrEnCours = true
        erreurOcr = null
        scope.launch {
            try {
                val texte = source()
                if (texte.isBlank()) {
                    erreurOcr = "Aucun texte lisible sur cette image. " +
                        "Cadre la face avant de la boîte et réessaie."
                } else {
                    onTexteReconnu(texte)
                }
            } catch (e: Exception) {
                erreurOcr = "Lecture du texte impossible : ${e.message ?: "erreur inconnue"}"
            } finally {
                ocrEnCours = false
            }
        }
    }

    val galerie = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            lancerOcr { OcrBoite.reconnaitreUri(context, uri) }
        }
    }
    val choisirImage: () -> Unit = {
        galerie.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
        )
    }

    val onCode: (String) -> Unit = { code ->
        if (!chargement && !ocrEnCours) {
            chargement = true
            erreur = null
            scope.launch {
                try {
                    val medicament = store.ficheParCode(code)
                    onTrouve(medicament, code)
                } catch (e: ArmoireException) {
                    if (e.code == 404) {
                        // Repli produit non médicamenteux (Open Food Facts).
                        onNonMedicament(code)
                    } else {
                        erreur = e.message
                    }
                } catch (e: Exception) {
                    erreur = "Recherche impossible : ${e.message ?: "erreur inconnue"}"
                } finally {
                    chargement = false
                }
            }
        }
    }

    if (!permission) {
        Box(
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(24.dp),
            contentAlignment = Alignment.Center,
        ) {
            EmptyState(
                icone = Icons.Filled.CameraAlt,
                titre = "Caméra non autorisée",
                message = "Armoire a besoin de la caméra pour lire le code-barres de la boîte. " +
                    "Aucune image n'est envoyée : la lecture se fait sur le téléphone. " +
                    "Tu peux aussi choisir une image existante, sans caméra.",
                action = {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Button(onClick = {
                            lanceurPermission.launch(Manifest.permission.CAMERA)
                        }) { Text("Autoriser la caméra") }
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(onClick = { choisirImage() }) {
                            Icon(
                                Icons.Filled.PhotoLibrary,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Choisir une image")
                        }
                        TextButton(onClick = {
                            val intent = Intent(
                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.fromParts("package", context.packageName, null),
                            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            context.startActivity(intent)
                        }) { Text("Ouvrir les réglages de l'application") }
                    }
                },
            )
        }
        return
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    val launcherCamera = remember { PreviewView(context) }
    val executor = remember { Executors.newSingleThreadExecutor() }
    val scanner = remember {
        BarcodeScanning.getClient(
            BarcodeScannerOptions.Builder()
                .setBarcodeFormats(
                    Barcode.FORMAT_EAN_13,
                    Barcode.FORMAT_EAN_8,
                    Barcode.FORMAT_CODE_128,
                )
                .build()
        )
    }
    val onCodeActuel by rememberUpdatedState(onCode)
    val analyseur = remember {
        AnalyseurCodeBarres(scanner) { valeur -> onCodeActuel(valeur) }
    }

    var camera by remember { mutableStateOf<Camera?>(null) }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var erreurCamera by remember { mutableStateOf<String?>(null) }
    var torche by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            try {
                val provider = future.get()
                val preview = Preview.Builder().build().also {
                    it.setSurfaceProvider(launcherCamera.surfaceProvider)
                }
                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                analysis.setAnalyzer(executor, analyseur)
                val capture = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                    .build()
                imageCapture = capture
                provider.unbindAll()
                camera = provider.bindToLifecycle(
                    lifecycleOwner,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    analysis,
                    capture,
                )
            } catch (e: Exception) {
                erreurCamera = "Caméra indisponible : ${e.message ?: "erreur inconnue"}"
            }
        }, ContextCompat.getMainExecutor(context))

        onDispose {
            runCatching {
                ProcessCameraProvider.getInstance(context).get().unbindAll()
            }
            scanner.close()
            executor.shutdown()
        }
    }

    LaunchedEffect(torche, camera) {
        runCatching { camera?.cameraControl?.enableTorch(torche) }
    }

    fun prendrePhoto() {
        val capture = imageCapture
        if (capture == null) {
            erreurOcr = "Caméra indisponible : impossible de prendre la photo."
            return
        }
        if (ocrEnCours) return
        val fichier = File(context.cacheDir, "photo_boite_${System.currentTimeMillis()}.jpg")
        val options = ImageCapture.OutputFileOptions.Builder(fichier).build()
        ocrEnCours = true
        erreurOcr = null
        capture.takePicture(
            options,
            ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                    scope.launch {
                        try {
                            val texte = OcrBoite.reconnaitreFichier(fichier)
                            if (texte.isBlank()) {
                                erreurOcr = "Aucun texte lisible sur cette photo. " +
                                    "Cadre la face avant de la boîte et réessaie."
                            } else {
                                onTexteReconnu(texte)
                            }
                        } catch (e: Exception) {
                            erreurOcr = "Lecture du texte impossible : " +
                                (e.message ?: "erreur inconnue")
                        } finally {
                            ocrEnCours = false
                            fichier.delete()
                        }
                    }
                }

                override fun onError(exception: ImageCaptureException) {
                    ocrEnCours = false
                    erreurOcr = "Photo impossible : ${exception.message ?: "erreur caméra"}"
                }
            },
        )
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = {
                launcherCamera.apply {
                    scaleType = PreviewView.ScaleType.FILL_CENTER
                    implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                }
            },
            modifier = Modifier.fillMaxSize(),
        )

        // Cadre de visée + assombrissement autour.
        Canvas(Modifier.fillMaxSize()) {
            val largeur = size.width
            val hauteur = size.height
            val cadreL = min(largeur * 0.82f, 520.dp.toPx())
            val cadreH = cadreL * 0.52f
            val gauche = (largeur - cadreL) / 2f
            val haut = (hauteur - cadreH) / 2f - 24.dp.toPx()
            val bas = haut + cadreH
            val voile = Color.Black.copy(alpha = 0.45f)
            drawRect(voile, Offset(0f, 0f), androidx.compose.ui.geometry.Size(largeur, haut))
            drawRect(
                voile,
                Offset(0f, bas),
                androidx.compose.ui.geometry.Size(largeur, hauteur - bas),
            )
            drawRect(voile, Offset(0f, haut), androidx.compose.ui.geometry.Size(gauche, cadreH))
            drawRect(
                voile,
                Offset(gauche + cadreL, haut),
                androidx.compose.ui.geometry.Size(largeur - gauche - cadreL, cadreH),
            )

            val epaisseur = 3.dp.toPx()
            val longueur = 30.dp.toPx()
            val blanc = Color.White
            // Coins : deux traits par coin.
            listOf(
                Offset(gauche, haut) to Offset(gauche + longueur, haut),
                Offset(gauche, haut) to Offset(gauche, haut + longueur),
                Offset(gauche + cadreL, haut) to Offset(gauche + cadreL - longueur, haut),
                Offset(gauche + cadreL, haut) to Offset(gauche + cadreL, haut + longueur),
                Offset(gauche, bas) to Offset(gauche + longueur, bas),
                Offset(gauche, bas) to Offset(gauche, bas - longueur),
                Offset(gauche + cadreL, bas) to Offset(gauche + cadreL - longueur, bas),
                Offset(gauche + cadreL, bas) to Offset(gauche + cadreL, bas - longueur),
            ).forEach { (a, b) ->
                drawLine(blanc, a, b, epaisseur, StrokeCap.Round)
            }
        }

        // Titre + torche
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "Scanner une boîte",
                style = MaterialTheme.typography.titleLarge,
                color = Color.White,
            )
            IconButton(
                onClick = { torche = !torche },
                modifier = Modifier
                    .background(Color.Black.copy(alpha = 0.45f), CircleShape)
                    .size(44.dp),
            ) {
                Icon(
                    if (torche) Icons.Filled.FlashOn else Icons.Filled.FlashOff,
                    contentDescription = if (torche) "Éteindre la torche" else "Allumer la torche",
                    tint = Color.White,
                )
            }
        }

        // Consignes / erreurs, au-dessus de la barre de navigation.
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val messageErreur = erreur ?: erreurCamera ?: erreurOcr
            if (messageErreur != null) {
                Surface(
                    color = Color(0xFF3B0A0A).copy(alpha = 0.92f),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            messageErreur,
                            color = Color(0xFFFFDAD6),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = {
                            erreur = null
                            erreurCamera = null
                            erreurOcr = null
                        }) {
                            Text("Fermer", color = Color.White)
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
            }

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = { prendrePhoto() },
                    enabled = !chargement && !ocrEnCours,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                ) {
                    Icon(
                        Icons.Filled.PhotoCamera,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Photo de la boîte", maxLines = 1)
                }
                OutlinedButton(
                    onClick = { choisirImage() },
                    enabled = !chargement && !ocrEnCours,
                    modifier = Modifier.weight(1f),
                    border = BorderStroke(1.dp, Color.White),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                ) {
                    Icon(
                        Icons.Filled.PhotoLibrary,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Choisir une image", maxLines = 1)
                }
            }
            Spacer(Modifier.height(10.dp))

            Surface(
                color = Color.Black.copy(alpha = 0.58f),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        when {
                            ocrEnCours -> "Lecture du texte…"
                            chargement -> "Recherche du médicament…"
                            else -> "Vise le code-barres de la boîte"
                        },
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "EAN-13 · EAN-8 · CODE-128 — ou photographie la face avant : " +
                            "tout est lu sur le téléphone.",
                        color = Color.White.copy(alpha = 0.75f),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }

        if (chargement || ocrEnCours) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.25f)),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = Color.White)
                    Spacer(Modifier.height(10.dp))
                    Text(
                        if (ocrEnCours) "Lecture du texte…" else "Recherche du médicament…",
                        color = Color.White,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
    }
}

/**
 * Analyseur ML Kit : ne remonte qu'un code numérique plausible (CIP7/CIS/CIP13),
 * avec un anti-rebond pour éviter les appels serveur en rafale.
 */
private class AnalyseurCodeBarres(
    private val scanner: com.google.mlkit.vision.barcode.BarcodeScanner,
    private val onCode: (String) -> Unit,
) : ImageAnalysis.Analyzer {

    private val occupe = AtomicBoolean(false)
    private var dernierCode = ""
    private var dernierAt = 0L

    override fun analyze(image: ImageProxy) {
        val media = image.image
        if (media == null) {
            image.close()
            return
        }
        if (!occupe.compareAndSet(false, true)) {
            image.close()
            return
        }
        val entree = InputImage.fromMediaImage(media, image.imageInfo.rotationDegrees)
        scanner.process(entree)
            .addOnSuccessListener { codes ->
                val maintenant = SystemClock.elapsedRealtime()
                for (code in codes) {
                    val valeur = code.rawValue ?: continue
                    val chiffres = valeur.filter { it.isDigit() }
                    val estNumerique = chiffres.length == valeur.length ||
                        (valeur.startsWith("]") && chiffres.length >= 7)
                    if (estNumerique && chiffres.length in 7..14 &&
                        (chiffres != dernierCode || maintenant - dernierAt > 4000)
                    ) {
                        dernierCode = chiffres
                        dernierAt = maintenant
                        onCode(chiffres)
                        break
                    }
                }
            }
            .addOnCompleteListener {
                occupe.set(false)
                image.close()
            }
    }
}
