package com.fabrice.armoire

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/** Erreur portant un code HTTP (0 = réseau / réponse illisible). */
class ApiException(val status: Int, override val message: String) : Exception(message)

/**
 * Client HTTP de l'API Armoire. Volontairement sans Retrofit :
 * OkHttp + org.json, plus un cache JSON sur disque des dernières fiches.
 */
class ArmoireApi(private val prefs: Prefs, private val cacheDir: File) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    private val dossierCache = File(cacheDir, "fiches")

    // ------------------------------------------------------------ appels publics

    suspend fun health(): Health = withContext(Dispatchers.IO) {
        val json = JSONObject(executer("/health"))
        Health(
            ok = json.optBoolean("ok", false),
            medicaments = json.optInt("medicaments"),
            presentations = json.optInt("presentations"),
            fiches = json.optInt("fiches"),
        )
    }

    suspend fun scan(code: String): ScanResult = withContext(Dispatchers.IO) {
        val propre = code.filter { it.isDigit() }
        if (propre.isBlank()) throw ApiException(0, "Code-barres illisible.")
        try {
            val texte = executer("/scan/$propre")
            val med = parseMedicament(texte)
            ecrireCache(propre, texte)
            ecrireCache(med.cis, texte)
            ScanResult(med, depuisCache = false)
        } catch (e: ApiException) {
            if (e.status == 404) throw e
            val cache = lireCache(propre) ?: throw e
            ScanResult(parseMedicament(cache), depuisCache = true)
        } catch (e: IOException) {
            val cache = lireCache(propre)
                ?: throw ApiException(0, "Pas de connexion au serveur. Vérifie le réseau et l'URL dans les Réglages.")
            ScanResult(parseMedicament(cache), depuisCache = true)
        }
    }

    suspend fun medicament(cis: String): ScanResult = withContext(Dispatchers.IO) {
        val propre = cis.filter { it.isDigit() }
        try {
            val texte = executer("/medicament/$propre")
            val med = parseMedicament(texte)
            ecrireCache(med.cis, texte)
            ScanResult(med, depuisCache = false)
        } catch (e: ApiException) {
            if (e.status == 404) throw e
            val cache = lireCache(propre) ?: throw e
            ScanResult(parseMedicament(cache), depuisCache = true)
        } catch (e: IOException) {
            val cache = lireCache(propre)
                ?: throw ApiException(0, "Pas de connexion au serveur. Vérifie le réseau et l'URL dans les Réglages.")
            ScanResult(parseMedicament(cache), depuisCache = true)
        }
    }

    suspend fun search(q: String, sansOrdonnance: Boolean, limite: Int = 25): SearchResponse =
        withContext(Dispatchers.IO) {
            val terme = URLEncoder.encode(q.trim(), "UTF-8")
            val json = JSONObject(
                executer("/search?q=$terme&sans_ordonnance=$sansOrdonnance&limite=$limite")
            )
            SearchResponse(
                resultats = json.optJSONArray("resultats").mapObjects { SearchResult.from(it) },
                symptome = json.optBoolean("symptome", false),
                terme = json.optString("terme", q),
                nombre = json.optInt("nombre", 0),
            )
        }

    suspend fun library(): List<Boite> = withContext(Dispatchers.IO) {
        val json = JSONObject(executer("/library"))
        json.optJSONArray("boites").mapObjects { Boite.from(it) }
    }

    suspend fun expiring(jours: Int = 60): List<Boite> = withContext(Dispatchers.IO) {
        val json = JSONObject(executer("/library/expiring?jours=$jours"))
        json.optJSONArray("boites").mapObjects { Boite.from(it) }
    }

    suspend fun ajouterBoite(
        code: String,
        peremption: String,
        quantite: Int = 1,
        note: String? = null,
    ): AddedBoite = withContext(Dispatchers.IO) {
        val corps = JSONObject()
            .put("code", code)
            .put("peremption", peremption)
            .put("quantite", quantite)
        if (note != null) corps.put("note", note)
        val json = JSONObject(executer("/library", method = "POST", corps = corps))
        AddedBoite(
            id = json.optInt("id"),
            cis = json.stringOrNull("cis"),
            cip13 = json.stringOrNull("cip13"),
            peremption = json.optString("peremption", peremption),
        )
    }

    suspend fun supprimerBoite(id: Int) = withContext(Dispatchers.IO) {
        executer("/library/$id", method = "DELETE")
        Unit
    }

    // ------------------------------------------------------------ HTTP

    private fun executer(
        chemin: String,
        method: String = "GET",
        corps: JSONObject? = null,
    ): String {
        val url = Prefs.normaliserUrl(prefs.serverUrl) + chemin
        val builder = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
        // La clé est optionnelle : sans clé, le serveur utilise le compte par défaut.
        if (prefs.apiKey.isNotBlank()) {
            builder.header("X-API-Key", prefs.apiKey)
        }

        when {
            method == "POST" && corps != null -> builder.post(
                corps.toString().toRequestBody(JSON)
            )
            method == "DELETE" -> builder.delete()
            else -> builder.get()
        }

        return try {
            client.newCall(builder.build()).execute().use { reponse ->
                val texte = reponse.body?.string().orEmpty()
                if (!reponse.isSuccessful) {
                    val detail = runCatching {
                        JSONObject(texte).optString("detail")
                    }.getOrNull().orEmpty()
                    val message = when (reponse.code) {
                        401 -> "Clé API refusée. Vérifie la clé dans les Réglages."
                        404 -> detail.ifBlank { "Produit absent de la base des médicaments." }
                        400 -> detail.ifBlank { "Requête refusée par le serveur (format invalide)." }
                        else -> detail.ifBlank { "Le serveur a répondu ${reponse.code}." }
                    }
                    throw ApiException(reponse.code, message)
                }
                texte
            }
        } catch (e: java.net.SocketTimeoutException) {
            throw ApiException(0, "Le serveur met trop de temps à répondre.")
        } catch (e: java.net.UnknownHostException) {
            throw ApiException(0, "Serveur introuvable. Vérifie l'URL dans les Réglages.")
        } catch (e: java.net.ConnectException) {
            throw ApiException(0, "Connexion refusée. Le serveur est-il démarré ?")
        }
    }

    // ------------------------------------------------------------ cache disque

    private fun parseMedicament(texte: String): Medicament = try {
        Medicament.from(JSONObject(texte))
    } catch (e: JSONException) {
        throw ApiException(0, "Réponse du serveur illisible.")
    }

    private fun fichierCache(cle: String): File {
        val nom = cle.replace(Regex("[^0-9A-Za-z]"), "_").take(40) + ".json"
        return File(dossierCache, nom)
    }

    private fun ecrireCache(cle: String, texte: String) {
        runCatching {
            if (!dossierCache.exists()) dossierCache.mkdirs()
            fichierCache(cle).writeText(texte)
        }
    }

    private fun lireCache(cle: String): String? = runCatching {
        val f = fichierCache(cle)
        if (f.exists()) f.readText() else null
    }.getOrNull()

    companion object {
        private val JSON = "application/json; charset=utf-8".toMediaType()
    }
}
