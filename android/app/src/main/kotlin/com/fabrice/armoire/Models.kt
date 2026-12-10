package com.fabrice.armoire

/** Un médicament tel qu'affiché par l'écran Fiche. */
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
    val momentPrise: String? = null,
    val doseMax: String? = null,
    val classePharma: String? = null,
    val atc: String? = null,
    val noticeClair: String? = null,
)

data class Presentation(
    val cip13: String?,
    val cip7: String?,
    val libelle: String?,
    val prix: Double?,
)

data class Composition(val substance: String?, val dosage: String?)

data class DansBibliotheque(
    val quantite: Int,
    val peremption: String?,
    val boiteId: Int? = null,
    val dernierePrise: String? = null,
    val prisesSemaine: Int = 0,
    /** Total du conditionnement, null si l'utilisateur ne l'a pas saisi. */
    val comprimesTotal: Int? = null,
    /** Comprimés restants, null si le stock n'est pas suivi. */
    val comprimesRestants: Int? = null,
)

/** Une boîte de l'armoire locale. */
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
    val rappelHeure: String? = null,
    val rappelActif: Boolean = false,
    val rappelQuantite: String? = null,
    val rappelJours: Int = 0,
    val rappelDebut: String? = null,
    val rappelHeures: List<String> = emptyList(),
    val dernierePrise: String? = null,
    val prisesSemaine: Int = 0,
    val comprimesTotal: Int? = null,
    val comprimesRestants: Int? = null,
)

/** Une prise enregistrée dans le journal. */
data class Prise(
    val id: Int,
    val boiteId: Int,
    val cis: String?,
    val prisLe: String?,
)

data class SearchResult(
    val cis: String,
    val denomination: String,
    val forme: String?,
    val sansOrdonnance: Boolean,
    val extrait: String?,
    val dansBibliotheque: DansBibliotheque?,
)

data class SearchResponse(
    val resultats: List<SearchResult>,
    val symptome: Boolean,
    val terme: String,
    val nombre: Int,
)

/** Résultat de la reconnaissance de texte sur photo. */
data class CorrespondanceOcr(
    val cis: String,
    val denomination: String,
    val forme: String?,
    val motsTrouves: List<String>,
    val motsTotal: Int,
    val score: Int,
)

data class AddedBoite(val id: Int, val cis: String?, val cip13: String?, val peremption: String)
