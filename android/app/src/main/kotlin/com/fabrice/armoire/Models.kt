package com.fabrice.armoire

import org.json.JSONArray
import org.json.JSONObject

/** Un médicament tel que renvoyé par /scan et /medicament. */
data class Medicament(
    val cis: String,
    val denomination: String,
    val forme: String?,
    val voie: String?,
    val titulaire: String?,
    val surveillance: String?,
    val surOrdonnance: Boolean,
    val sansOrdonnance: Boolean,
    val conditionPrescription: String?,
    val indications: String?,
    val posologie: String?,
    val noticeUrl: String?,
    val presentations: List<Presentation>,
    val composition: List<Composition>,
    val ficheDisponible: Boolean,
    val dansBibliotheque: DansBibliotheque?,
) {
    val badgeSansOrdonnance: Boolean get() = sansOrdonnance

    companion object {
        fun from(o: JSONObject): Medicament = Medicament(
            cis = o.optString("cis"),
            denomination = o.optString("denomination", "Médicament inconnu"),
            forme = o.stringOrNull("forme"),
            voie = o.stringOrNull("voie"),
            titulaire = o.stringOrNull("titulaire"),
            surveillance = o.stringOrNull("surveillance"),
            surOrdonnance = o.optBoolean("sur_ordonnance", false),
            sansOrdonnance = o.optBoolean("sans_ordonnance", !o.optBoolean("sur_ordonnance", false)),
            conditionPrescription = o.stringOrNull("condition_prescription"),
            indications = o.stringOrNull("indications"),
            posologie = o.stringOrNull("posologie"),
            noticeUrl = o.stringOrNull("notice_url"),
            presentations = o.optJSONArray("presentations").mapObjects { Presentation.from(it) },
            composition = o.optJSONArray("composition").mapObjects { Composition.from(it) },
            ficheDisponible = o.optBoolean("fiche_disponible", false),
            dansBibliotheque = o.optJSONObject("dans_bibliotheque")?.let { DansBibliotheque.from(it) },
        )
    }
}

data class Presentation(
    val cip13: String?,
    val cip7: String?,
    val libelle: String?,
    val prix: Double?,
) {
    companion object {
        fun from(o: JSONObject) = Presentation(
            cip13 = o.stringOrNull("cip13"),
            cip7 = o.stringOrNull("cip7"),
            libelle = o.stringOrNull("libelle"),
            prix = if (o.has("prix") && !o.isNull("prix")) o.optDouble("prix") else null,
        )
    }
}

data class Composition(val substance: String?, val dosage: String?) {
    companion object {
        fun from(o: JSONObject) = Composition(
            substance = o.stringOrNull("substance"),
            dosage = o.stringOrNull("dosage"),
        )
    }
}

data class DansBibliotheque(val quantite: Int, val peremption: String?) {
    companion object {
        fun from(o: JSONObject) = DansBibliotheque(
            quantite = o.optInt("quantite", 1),
            peremption = o.stringOrNull("peremption"),
        )
    }
}

/** Une boîte de l'armoire (GET /library). */
data class Boite(
    val id: Int,
    val cis: String?,
    val cip13: String?,
    val peremption: String?,
    val quantite: Int,
    val ajouteLe: String?,
    val note: String?,
    val denomination: String,
    val surOrdonnance: Boolean,
    val statut: String,
) {
    companion object {
        fun from(o: JSONObject) = Boite(
            id = o.optInt("id"),
            cis = o.stringOrNull("cis"),
            cip13 = o.stringOrNull("cip13"),
            peremption = o.stringOrNull("peremption"),
            quantite = o.optInt("quantite", 1),
            ajouteLe = o.stringOrNull("ajoute_le"),
            note = o.stringOrNull("note"),
            denomination = o.optString("denomination", "Boîte sans nom"),
            surOrdonnance = o.optBoolean("sur_ordonnance", false),
            statut = o.optString("statut", "inconnu"),
        )
    }
}

data class SearchResult(
    val cis: String,
    val denomination: String,
    val forme: String?,
    val sansOrdonnance: Boolean,
    val extrait: String?,
    val dansBibliotheque: DansBibliotheque?,
) {
    companion object {
        fun from(o: JSONObject) = SearchResult(
            cis = o.optString("cis"),
            denomination = o.optString("denomination", "Médicament"),
            forme = o.stringOrNull("forme"),
            sansOrdonnance = o.optBoolean("sans_ordonnance", false),
            extrait = o.stringOrNull("extrait"),
            dansBibliotheque = o.optJSONObject("dans_bibliotheque")?.let { DansBibliotheque.from(it) },
        )
    }
}

data class SearchResponse(
    val resultats: List<SearchResult>,
    val symptome: Boolean,
    val terme: String,
    val nombre: Int,
)

data class Health(
    val ok: Boolean,
    val medicaments: Int,
    val presentations: Int,
    val fiches: Int,
)

data class ScanResult(val medicament: Medicament, val depuisCache: Boolean)

data class AddedBoite(val id: Int, val cis: String?, val cip13: String?, val peremption: String)

// ---------------------------------------------------------------- utilitaires JSON

internal fun JSONObject.stringOrNull(key: String): String? {
    if (!has(key) || isNull(key)) return null
    return optString(key).takeIf { it.isNotBlank() && it != "null" }
}

internal fun <T> JSONArray?.mapObjects(f: (JSONObject) -> T): List<T> {
    if (this == null) return emptyList()
    val out = ArrayList<T>(length())
    for (i in 0 until length()) {
        optJSONObject(i)?.let { out.add(f(it)) }
    }
    return out
}
