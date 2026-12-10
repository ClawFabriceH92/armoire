package com.fabrice.armoire

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.ZipInputStream

/**
 * Mise à jour de la base médicaments, sans réinstaller l'application.
 *
 * Source : la prérelease `db-latest` du dépôt, qui contient la base compressée
 * et un manifeste (date, empreinte SHA-256, taille). La base de référence est
 * remplacée table par table ; l'armoire de l'utilisateur (boîte, prises) n'est
 * jamais touchée.
 */
object MajBase {

    /**
     * L'API est utilisée plutôt que l'URL de téléchargement directe : les
     * assets passent par un CDN qui peut servir plusieurs minutes l'ancienne
     * version, et une base « à jour » invisible est pire qu'une erreur.
     */
    private const val API_RELEASE =
        "https://api.github.com/repos/ClawFabriceH92/armoire/releases/tags/db-latest"
    private const val API_ASSET =
        "https://api.github.com/repos/ClawFabriceH92/armoire/releases/assets/"

    data class Info(
        val baseLe: String,
        val url: String,
        val sha256: String,
        val taille: Long,
    )

    /**
     * Lit le manifeste publié (notes de la release). Null si hors ligne.
     * Aucune exception ne remonte : le lancement de l'application ne doit
     * jamais dépendre du réseau.
     */
    suspend fun disponible(): Info? = withContext(Dispatchers.IO) {
        runCatching { lireManifeste() }.getOrNull()
    }

    private fun lireManifeste(): Info? {
        val conn = (URL(API_RELEASE).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "Armoire-Android")
            connectTimeout = 8000
            readTimeout = 8000
        }
        try {
            if (conn.responseCode != 200) return null
            val release = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })

            // Manifeste = bloc JSON dans les notes de la release.
            val notes = release.optString("body")
            val debut = notes.indexOf('{')
            val fin = notes.lastIndexOf('}')
            if (debut < 0 || fin <= debut) return null
            val manifeste = JSONObject(notes.substring(debut, fin + 1))

            // Téléchargement par identifiant d'asset : contenu frais garanti.
            val assets = release.optJSONArray("assets") ?: return null
            var identifiant = 0L
            for (i in 0 until assets.length()) {
                val a = assets.getJSONObject(i)
                if (a.optString("name") == "armoire-db.zip") {
                    identifiant = a.optLong("id")
                    break
                }
            }
            if (identifiant == 0L) return null

            return Info(
                baseLe = manifeste.optString("base_le"),
                url = API_ASSET + identifiant,
                sha256 = manifeste.optString("sha256"),
                taille = manifeste.optLong("taille"),
            ).takeIf { it.baseLe.isNotBlank() }
        } finally {
            conn.disconnect()
        }
    }

    // ------------------------------------------------ vérification automatique

    private const val PREFS = "armoire_preferences"
    private const val CLE_DERNIERE_VERIF = "base_verifiee_le"
    private const val DELAI_VERIFICATION_MS = 24L * 60 * 60 * 1000

    /**
     * Vérifie la base au lancement, au plus une fois par 24 h.
     *
     * Le créneau n'est consommé que si le manifeste a pu être lu : une panne
     * réseau ne bloque pas la tentative du prochain lancement. L'installation
     * se fait sur le dispatcher IO, donc sans bloquer l'UI. Toute erreur est
     * silencieuse (retour null), une nouvelle tentative aura lieu après le délai.
     *
     * @return le nombre de médicaments si une nouvelle base a été installée, sinon null.
     */
    suspend fun verifierAuLancement(context: Context, store: LocalStore): Int? =
        withContext(Dispatchers.IO) {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val maintenant = System.currentTimeMillis()
            val derniere = prefs.getLong(CLE_DERNIERE_VERIF, 0L)
            if (derniere > 0 && maintenant - derniere < DELAI_VERIFICATION_MS) {
                return@withContext null
            }
            val info = disponible() ?: return@withContext null
            // Créneau consommé seulement après une lecture réussie du manifeste.
            prefs.edit().putLong(CLE_DERNIERE_VERIF, maintenant).apply()
            if (!basePlusRecente(info.baseLe, store.baseLe())) return@withContext null
            runCatching {
                installer(context, store, info)
                store.nombreMedicaments()
            }.getOrNull()
        }

    /** Vrai si la base distante (AAAA-MM-JJ) est strictement plus récente. */
    fun basePlusRecente(distante: String?, locale: String?): Boolean {
        val d = distante?.trim().orEmpty()
        if (d.isEmpty()) return false
        val l = locale?.trim().orEmpty()
        if (l.isEmpty()) return true
        // Dates ISO : l'ordre lexicographique est l'ordre chronologique.
        return d > l
    }

    /**
     * Télécharge l'archive, vérifie son empreinte, extrait la base puis
     * l'installe. Toute anomalie laisse la base actuelle en place.
     */
    suspend fun installer(
        context: Context,
        store: LocalStore,
        info: Info,
        onEtape: (String) -> Unit = {},
    ): Unit = withContext(Dispatchers.IO) {
        android.util.Log.d("ArmoireMaj", "début installation base ${info.baseLe} url=${info.url}")
        onEtape("Téléchargement de la base…")
        val archive = File(context.cacheDir, "armoire-db.zip")
        val client = (URL(info.url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            setRequestProperty("Accept", "application/octet-stream")
            setRequestProperty("User-Agent", "Armoire-Android")
            instanceFollowRedirects = true
            connectTimeout = 15_000
            readTimeout = 180_000
        }
        try {
            if (client.responseCode != 200) {
                throw ArmoireException(502, "Téléchargement refusé (${client.responseCode}).")
            }
            client.inputStream.use { entree ->
                archive.outputStream().use { sortie -> entree.copyTo(sortie, 64 * 1024) }
            }
        } finally {
            client.disconnect()
        }

        if (info.taille > 0 && archive.length() != info.taille) {
            archive.delete()
            throw ArmoireException(502, "Archive incomplète, réessaie.")
        }
        if (info.sha256.isNotBlank()) {
            // Digest par blocs : l'archive fait ~20 Mo, inutile de la charger
            // entière en mémoire sur un téléphone à faible RAM.
            val digest = MessageDigest.getInstance("SHA-256")
            archive.inputStream().use { entree ->
                val tampon = ByteArray(64 * 1024)
                while (true) {
                    val lus = entree.read(tampon)
                    if (lus <= 0) break
                    digest.update(tampon, 0, lus)
                }
            }
            val empreinte = digest.digest().joinToString("") { "%02x".format(it) }
            if (!empreinte.equals(info.sha256, ignoreCase = true)) {
                archive.delete()
                throw ArmoireException(502, "Empreinte incorrecte, base non installée.")
            }
        }

        android.util.Log.d("ArmoireMaj", "archive ${archive.length()} octets")
        onEtape("Extraction…")
        val extraite = File(context.cacheDir, "armoire-neuve.db")
        extraite.delete()
        ZipInputStream(archive.inputStream().buffered()).use { zip ->
            var entree = zip.nextEntry
            while (entree != null) {
                if (entree.name == "armoire.db") {
                    extraite.outputStream().use { sortie -> zip.copyTo(sortie, 64 * 1024) }
                    break
                }
                entree = zip.nextEntry
            }
        }
        archive.delete()
        if (!extraite.exists() || extraite.length() < 1_000_000) {
            extraite.delete()
            throw ArmoireException(502, "Base illisible dans l'archive.")
        }

        android.util.Log.d("ArmoireMaj", "base extraite ${extraite.length()} octets")
        onEtape("Installation…")
        try {
            store.installerBaseReference(extraite)
            android.util.Log.d("ArmoireMaj", "base installée, date=${store.baseLe()}")
        } catch (e: Exception) {
            android.util.Log.e("ArmoireMaj", "échec installation", e)
            throw e
        } finally {
            extraite.delete()
        }
    }
}
