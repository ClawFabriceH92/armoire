package com.fabrice.armoire

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Produit non médicamenteux trouvé dans Open Food Facts. */
data class ProduitExterne(
    val code: String,
    val nom: String,
    val marque: String?,
    val quantite: String?,
    val nomGenerique: String?,
) {
    /** Libellé stocké dans la table `boite` : « nom marque ». */
    val libelle: String
        get() = listOfNotNull(
            nom.takeIf { it.isNotBlank() },
            marque?.takeIf { it.isNotBlank() },
        ).joinToString(" ").trim().ifBlank { "Produit $code" }
}

/**
 * Repli Open Food Facts, utilisé UNIQUEMENT quand le code scanné n'existe pas
 * dans la base médicament embarquée. Aucune donnée n'est écrasée : le produit
 * est présenté comme « non issu de la BDPM ».
 */
object OpenFoodFacts {

    private const val BASE = "https://world.openfoodfacts.org/api/v2/product/"
    private val USER_AGENT = "Armoire/${BuildConfig.VERSION_NAME} (Android)"

    private val client = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .callTimeout(6, TimeUnit.SECONDS)
        .build()

    sealed class Resultat {
        data class Trouve(val produit: ProduitExterne) : Resultat()
        data object Inconnu : Resultat()
        data class Erreur(val message: String) : Resultat()
    }

    suspend fun chercher(code: String): Resultat = withContext(Dispatchers.IO) {
        val propre = code.filter { it.isDigit() }
        if (propre.isBlank()) {
            return@withContext Resultat.Erreur("Code-barres illisible.")
        }
        val url = "$BASE$propre.json?fields=product_name,brands,quantity,generic_name"
        val requete = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json")
            .build()

        try {
            client.newCall(requete).execute().use { reponse ->
                if (reponse.code == 404) return@withContext Resultat.Inconnu
                if (!reponse.isSuccessful) {
                    return@withContext Resultat.Erreur(
                        "Open Food Facts a répondu ${reponse.code}."
                    )
                }
                val texte = reponse.body?.string().orEmpty()
                val json = JSONObject(texte)
                if (!statutTrouve(json.opt("status"))) {
                    return@withContext Resultat.Inconnu
                }
                val produit = json.optJSONObject("product")
                    ?: return@withContext Resultat.Inconnu
                val nom = produit.optString("product_name").trim()
                    .ifBlank { produit.optString("generic_name").trim() }
                    .ifBlank { "Produit $propre" }
                Resultat.Trouve(
                    ProduitExterne(
                        code = propre,
                        nom = nom,
                        marque = produit.optString("brands").trim().takeIf { it.isNotBlank() },
                        quantite = produit.optString("quantity").trim().takeIf { it.isNotBlank() },
                        nomGenerique = produit.optString("generic_name").trim()
                            .takeIf { it.isNotBlank() },
                    )
                )
            }
        } catch (e: IOException) {
            Resultat.Erreur("Réseau indisponible : ${e.message ?: "connexion impossible"}")
        } catch (e: JSONException) {
            Resultat.Erreur("Réponse illisible d'Open Food Facts.")
        }
    }

    private fun statutTrouve(statut: Any?): Boolean = when (statut) {
        is Number -> statut.toInt() == 1
        is Boolean -> statut
        is String -> statut == "1" || statut.equals("success", ignoreCase = true)
        else -> false
    }
}
