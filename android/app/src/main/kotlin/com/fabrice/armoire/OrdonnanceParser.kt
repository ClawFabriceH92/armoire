package com.fabrice.armoire

/**
 * Lecture d'une ordonnance à partir du texte OCR, sans réseau ni modèle de
 * langage : uniquement des règles sur les formulations courantes.
 *
 * Règle de sécurité, la même que pour les fiches : on ne calcule ni dose ni
 * quantité. Ce qui n'est pas écrit sur l'ordonnance reste vide, et l'écran de
 * revue demande confirmation avant de créer le moindre rappel.
 *
 * Limite assumée : ML Kit lit le texte imprimé. Une ordonnance manuscrite ne
 * donnera presque rien, et l'écran doit le dire plutôt que de deviner.
 */
object OrdonnanceParser {

    /** Une ligne de traitement proposée à partir du texte reconnu. */
    data class Ligne(
        val nom: String,
        val quantite: String? = null,
        val moments: List<String> = emptyList(),
        val jours: Int? = null,
        val texteSource: String = "",
    )

    private val FORMES = listOf(
        "comprimé", "comprime", "cp", "gélule", "gelule", "gellule", "sachet",
        "dose", "goutte", "bouffée", "bouffée", "suppositoire", "ampoule",
        "cuillère", "cuillere", "application", "patch", "spray", "collyre",
    )

    // Pas de \b final : en regex Java, « é » n'est pas un caractère de mot,
    // donc « 1 comprimé » ne matcherait pas après le « é ».
    private val QUANTITE = Regex(
        "(\\d+(?:[.,]\\d+)?)\\s*(" + FORMES.joinToString("|") + ")s?(?![a-zà-ÿ])",
        RegexOption.IGNORE_CASE,
    )

    private val FOIS_PAR_JOUR = Regex(
        "(\\d)\\s*(?:fois|x)\\s*(?:par|/)\\s*(?:jour|j)\\b",
        RegexOption.IGNORE_CASE,
    )

    private val MATIN_MIDI_SOIR = Regex("\\b(\\d)\\s*-\\s*(\\d)\\s*-\\s*(\\d)\\b")

    private val DUREE_JOURS = Regex(
        "(?:pendant\\s+)?(\\d{1,3})\\s*(?:jours?|j)\\b",
        RegexOption.IGNORE_CASE,
    )

    /** Heures proposées pour un nombre de prises par jour. */
    fun momentsPourFrequence(n: Int): List<String> = when (n) {
        1 -> listOf("08:00")
        2 -> listOf("08:00", "20:00")
        3 -> listOf("08:00", "12:00", "19:00")
        4 -> listOf("08:00", "12:00", "16:00", "20:00")
        else -> emptyList()
    }

    /** Heures proposées pour les moments écrits en clair. */
    private fun momentsEcrits(texte: String): List<String> {
        val t = texte.lowercase()
        val moments = mutableListOf<String>()
        if (Regex("\\bmatin\\b").containsMatchIn(t)) moments.add("08:00")
        if (Regex("\\bmidi\\b").containsMatchIn(t)) moments.add("12:00")
        if (Regex("\\b(soir|soirée|soiree)\\b").containsMatchIn(t)) moments.add("19:00")
        if (Regex("\\b(coucher|nuit)\\b").containsMatchIn(t)) moments.add("22:00")
        return moments.distinct().sorted()
    }

    /**
     * Découpe le texte reconnu en lignes de traitement.
     * Une ligne « posologie » (quantité ou fréquence ou durée) est rattachée au
     * médicament qui la précède.
     */
    fun analyser(texte: String): List<Ligne> {
        val lignes = texte.lines().map { it.trim() }.filter { it.length >= 3 }
        if (lignes.isEmpty()) return emptyList()

        val resultat = mutableListOf<Ligne>()
        var nomCourant: String? = null
        var bloc = StringBuilder()

        fun cloturer() {
            val nom = nomCourant ?: return
            val corps = bloc.toString()
            if (corps.isBlank() && resultat.none { it.nom == nom }) {
                // Un nom seul, sans posologie : on le garde, l'écran de revue
                // demandera les détails plutôt que d'inventer une prise.
                resultat.add(Ligne(nom = nom, texteSource = nom))
            } else {
                resultat.add(ligne(nom, corps))
            }
            bloc = StringBuilder()
        }

        for (ligne in lignes) {
            if (estLignePosologie(ligne)) {
                if (nomCourant != null) bloc.append(' ').append(ligne)
            } else if (ressembleANom(ligne)) {
                cloturer()
                nomCourant = nettoyerNom(ligne)
            } else if (nomCourant != null) {
                // Suite du nom sur deux lignes (forme galénique, dosage).
                nomCourant = (nomCourant + " " + ligne).take(80)
            }
        }
        cloturer()

        // Fusionne les doublons de nom (même médicament sur deux blocs).
        return resultat
            .filter { it.nom.isNotBlank() }
            .distinctBy { it.nom.uppercase() }
    }

    private fun ligne(nom: String, corps: String): Ligne {
        val quantite = QUANTITE.find(corps)?.value?.replaceFirstChar { it.uppercase() }
        val jours = DUREE_JOURS.find(corps)?.groupValues?.get(1)?.toIntOrNull()
            ?.takeIf { it in 1..365 }

        val ecrits = momentsEcrits(corps)
        val parFrequence = FOIS_PAR_JOUR.find(corps)?.groupValues?.get(1)?.toIntOrNull()
            ?.let { momentsPourFrequence(it) }
            .orEmpty()
        val parTriplet = MATIN_MIDI_SOIR.find(corps)?.groupValues?.drop(1)
            ?.mapNotNull { it.toIntOrNull() }
            ?.takeIf { it.size == 3 }
            ?.let { valeurs ->
                val heures = listOf("08:00", "12:00", "19:00")
                valeurs.mapIndexedNotNull { i, n -> if (n > 0) heures[i] else null }
            }
            .orEmpty()

        val moments = when {
            ecrits.isNotEmpty() -> ecrits
            parTriplet.isNotEmpty() -> parTriplet
            parFrequence.isNotEmpty() -> parFrequence
            else -> emptyList()
        }

        return Ligne(nom = nom, quantite = quantite, moments = moments, jours = jours, texteSource = corps.trim())
    }

    /** Une ligne porte une posologie si elle contient quantité, fréquence ou durée. */
    private fun estLignePosologie(ligne: String): Boolean {
        val l = ligne.lowercase()
        return QUANTITE.containsMatchIn(l) ||
            FOIS_PAR_JOUR.containsMatchIn(l) ||
            DUREE_JOURS.containsMatchIn(l) ||
            Regex("\\b(mat|midi|soir|coucher|jour|semaine)s?\\b").containsMatchIn(l) ||
            l.contains("1-0-1") || l.contains("-0-")
    }

    /**
     * Un nom de médicament : au moins 4 lettres, pas une phrase de posologie,
     * et pas les mentions d'en-tête d'une ordonnance.
     */
    private fun ressembleANom(ligne: String): Boolean {
        val l = ligne.lowercase()
        if (l.length < 4) return false
        val lettres = l.count { it.isLetter() }
        if (lettres < 4) return false
        if (l.startsWith("ordonnance") || l.startsWith("docteur") || l.startsWith("dr ")) return false
        if (l.contains("pharmacie") || l.contains("posologie") || l.contains("renouvel")) return false
        if (Regex("^\\d").containsMatchIn(l)) return false
        // Une ligne de posologie n'est jamais un nom.
        return !estLignePosologie(l)
    }

    private fun nettoyerNom(ligne: String): String =
        ligne.replace(Regex("\\s+"), " ")
            .trim()
            .take(80)
}
