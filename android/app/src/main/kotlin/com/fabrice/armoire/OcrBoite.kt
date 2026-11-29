package com.fabrice.armoire

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * OCR hors ligne via ML Kit (modèle latin embarqué).
 * L'image est redimensionnée à 1600 px de large maximum avant analyse, puis
 * recyclée systématiquement.
 */
object OcrBoite {

    private const val LARGEUR_MAX = 1600

    private val recognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    suspend fun reconnaitreFichier(fichier: File): String = withContext(Dispatchers.IO) {
        val bitmap = decoderFichier(fichier)
        try {
            extraire(bitmap)
        } finally {
            if (!bitmap.isRecycled) bitmap.recycle()
        }
    }

    suspend fun reconnaitreUri(context: Context, uri: Uri): String = withContext(Dispatchers.IO) {
        val bitmap = decoderUri(context, uri)
        try {
            extraire(bitmap)
        } finally {
            if (!bitmap.isRecycled) bitmap.recycle()
        }
    }

    private suspend fun extraire(bitmap: Bitmap): String =
        suspendCancellableCoroutine { continuation ->
            recognizer.process(InputImage.fromBitmap(bitmap, 0))
                .addOnSuccessListener { resultat ->
                    if (continuation.isActive) continuation.resume(resultat.text)
                }
                .addOnFailureListener { erreur ->
                    if (continuation.isActive) continuation.resumeWithException(erreur)
                }
        }

    private fun decoderFichier(fichier: File): Bitmap {
        val bornes = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(fichier.absolutePath, bornes)
        if (bornes.outWidth <= 0 || bornes.outHeight <= 0) {
            throw IOException("Image illisible.")
        }
        val options = BitmapFactory.Options().apply {
            inSampleSize = echantillon(bornes.outWidth, bornes.outHeight)
        }
        val brut = BitmapFactory.decodeFile(fichier.absolutePath, options)
            ?: throw IOException("Image illisible.")
        return finaliser(brut, orientationFichier(fichier))
    }

    private fun decoderUri(context: Context, uri: Uri): Bitmap {
        val bornes = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, bornes)
        }
        if (bornes.outWidth <= 0 || bornes.outHeight <= 0) {
            throw IOException("Image illisible.")
        }
        val options = BitmapFactory.Options().apply {
            inSampleSize = echantillon(bornes.outWidth, bornes.outHeight)
        }
        val brut = context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, options)
        } ?: throw IOException("Image illisible.")
        return finaliser(brut, orientationUri(context, uri))
    }

    /** Réduction par puissance de deux, pour ne pas décoder 12 Mpx en mémoire. */
    private fun echantillon(largeur: Int, hauteur: Int): Int {
        val plusGrand = maxOf(largeur, hauteur)
        var facteur = 1
        while (plusGrand / (facteur * 2) >= LARGEUR_MAX) {
            facteur *= 2
        }
        return facteur
    }

    private fun finaliser(brut: Bitmap, orientation: Int): Bitmap {
        val matrice = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrice.setScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrice.setRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrice.setScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrice.setRotate(90f)
                matrice.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_90 -> matrice.setRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrice.setRotate(-90f)
                matrice.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_270 -> matrice.setRotate(-90f)
        }

        var resultat = if (orientation == ExifInterface.ORIENTATION_NORMAL ||
            orientation == ExifInterface.ORIENTATION_UNDEFINED
        ) {
            brut
        } else {
            Bitmap.createBitmap(brut, 0, 0, brut.width, brut.height, matrice, true)
        }
        if (resultat !== brut && !brut.isRecycled) brut.recycle()

        if (resultat.width > LARGEUR_MAX) {
            val hauteur = (resultat.height * LARGEUR_MAX.toFloat() / resultat.width)
                .toInt()
                .coerceAtLeast(1)
            val redimensionne = Bitmap.createScaledBitmap(resultat, LARGEUR_MAX, hauteur, true)
            if (redimensionne !== resultat && !resultat.isRecycled) resultat.recycle()
            resultat = redimensionne
        }
        return resultat
    }

    private fun orientationFichier(fichier: File): Int = runCatching {
        ExifInterface(fichier.absolutePath).getAttributeInt(
            ExifInterface.TAG_ORIENTATION,
            ExifInterface.ORIENTATION_NORMAL,
        )
    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

    private fun orientationUri(context: Context, uri: Uri): Int = runCatching {
        context.contentResolver.openInputStream(uri)?.use { flux ->
            ExifInterface(flux).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL,
            )
        }
    }.getOrNull() ?: ExifInterface.ORIENTATION_NORMAL
}
