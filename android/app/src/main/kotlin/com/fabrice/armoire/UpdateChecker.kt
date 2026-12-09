package com.fabrice.armoire

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit

/**
 * Mise à jour via GitHub Releases (repo public, sans clé).
 * Même logique que le mécanisme éprouvé de Lumen : API releases/latest,
 * comparaison de versions, téléchargement puis installation par FileProvider.
 */
object UpdateChecker {

    const val REPO = "ClawFabriceH92/armoire"
    private const val API_LATEST = "https://api.github.com/repos/$REPO/releases/latest"

    data class UpdateInfo(
        val tag: String,
        val apkUrl: String,
        val isNewer: Boolean,
    )

    /** Récupère la dernière release. Lance une exception si le réseau échoue. */
    suspend fun fetch(): UpdateInfo? = withContext(Dispatchers.IO) {
        var conn: HttpURLConnection? = null
        try {
            conn = URL(API_LATEST).openConnection() as HttpURLConnection
            conn.requestMethod = "GET"
            conn.setRequestProperty("Accept", "application/vnd.github+json")
            conn.setRequestProperty("User-Agent", "Armoire-Android")
            conn.connectTimeout = 8000
            conn.readTimeout = 8000
            if (conn.responseCode != 200) return@withContext null

            val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
            val tag = json.optString("tag_name", "")
            if (tag.isBlank()) return@withContext null

            var apk = "https://github.com/$REPO/releases/download/$tag/Armoire-$tag.apk"
            val assets = json.optJSONArray("assets")
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val a = assets.getJSONObject(i)
                    if (a.optString("name", "").endsWith(".apk")) {
                        apk = a.optString("browser_download_url", apk)
                        break
                    }
                }
            }
            UpdateInfo(tag, apk, isNewerVersion(tag, BuildConfig.VERSION_NAME))
        } finally {
            conn?.disconnect()
        }
    }

    /** Vérification silencieuse : jamais d'exception, null si indisponible. */
    suspend fun latestOrNull(): UpdateInfo? = runCatching { fetch() }.getOrNull()

    /** true si `remote` (ex. « v1.2 ») est strictement supérieur à `local` (ex. « 1.1 »). */
    fun isNewerVersion(remote: String, local: String): Boolean {
        val r = remote.removePrefix("v").split(".")
            .mapNotNull { it.takeWhile { c -> c.isDigit() }.toIntOrNull() }
        val l = local.split(".")
            .mapNotNull { it.takeWhile { c -> c.isDigit() }.toIntOrNull() }
        for (i in 0 until maxOf(r.size, l.size)) {
            val a = r.getOrNull(i) ?: 0
            val b = l.getOrNull(i) ?: 0
            if (a != b) return a > b
        }
        return false
    }

    /** Télécharge l'APK dans cacheDir/updates et renvoie le fichier. Bloquant. */
    fun download(context: Context, info: UpdateInfo): File {
        val dossier = File(context.cacheDir, "updates").apply { mkdirs() }
        val cible = File(dossier, "armoire-${info.tag.removePrefix("v")}.apk")
        val client = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .build()
        val requete = Request.Builder()
            .url(info.apkUrl)
            .header("User-Agent", "Armoire-Android")
            .build()
        client.newCall(requete).execute().use { reponse ->
            if (!reponse.isSuccessful) {
                throw IllegalStateException("Téléchargement refusé (${reponse.code}).")
            }
            val corps = reponse.body ?: throw IllegalStateException("Réponse vide.")
            cible.outputStream().use { sortie ->
                corps.byteStream().copyTo(sortie)
            }
        }
        if (cible.length() < 10_000) {
            cible.delete()
            throw IllegalStateException("Le fichier téléchargé est invalide.")
        }
        return cible
    }

    /** Télécharge puis lance l'installateur (à appeler depuis un coroutine de l'UI). */
    suspend fun installerMiseAJour(context: Context, info: UpdateInfo) {
        val fichier = withContext(Dispatchers.IO) { download(context, info) }
        verifierApk(context, fichier)
        install(context, fichier)
    }

    /**
     * Contrôles avant de lancer l'installateur : le fichier doit être un APK
     * lisible, porter le bon nom de paquet et la même signature que l'app
     * installée. Sans ça Android échoue avec « application non installée »,
     * sans explication utile.
     */
    private fun verifierApk(context: Context, fichier: File) {
        val pm = context.packageManager
        val archive = if (Build.VERSION.SDK_INT >= 33) {
            pm.getPackageArchiveInfo(fichier.path, PackageManager.PackageInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageArchiveInfo(fichier.path, 0)
        } ?: throw IllegalStateException("Le fichier téléchargé n'est pas un APK valide.")

        if (archive.packageName != context.packageName) {
            throw IllegalStateException("APK d'une autre application, installation refusée.")
        }
        val empreinteTelechargee = empreinteSignature(context, fichier.path)
        val empreinteInstallee = empreinteSignature(context, null)
        if (empreinteTelechargee != null && empreinteInstallee != null &&
            empreinteTelechargee != empreinteInstallee
        ) {
            throw IllegalStateException(
                "Signature différente de l'application installée : désinstalle l'ancienne " +
                    "version puis installe celle-ci à la main.",
            )
        }
    }

    private fun empreinteSignature(context: Context, cheminApk: String?): String? {
        if (Build.VERSION.SDK_INT < 28) return null
        val pm = context.packageManager
        val info = if (cheminApk != null) {
            pm.getPackageArchiveInfo(cheminApk, PackageManager.GET_SIGNING_CERTIFICATES)
        } else {
            pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        }
        val signataire = info?.signingInfo?.apkContentsSigners?.firstOrNull() ?: return null
        return java.security.MessageDigest.getInstance("SHA-256")
            .digest(signataire.toByteArray())
            .joinToString("") { "%02x".format(it) }
    }

    /** Lance l'installateur, ou ouvre le réglage « installer des applis inconnues ». */
    fun install(context: Context, fichier: File) {
        if (!context.packageManager.canRequestPackageInstalls()) {
            Toast.makeText(
                context,
                "Autorise Armoire à installer des applications, puis réessaie.",
                Toast.LENGTH_LONG,
            ).show()
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}"),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(intent) }
            return
        }
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            fichier,
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            throw IllegalStateException(
                "Aucun installateur disponible. Télécharge l'APK depuis la page GitHub.",
            )
        }
    }
}
