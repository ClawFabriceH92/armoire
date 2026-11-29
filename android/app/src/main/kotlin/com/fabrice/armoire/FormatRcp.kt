package com.fabrice.armoire

/**
 * Bloc de texte mis en forme pour l'affichage d'une rubrique du RCP.
 * Fonction pure : aucun accès Android, testable isolément.
 */
sealed interface Bloc {
    data class Paragraphe(val texte: String) : Bloc
    data class Puce(val texte: String) : Bloc
    data class SousTitre(val texte: String) : Bloc
}

/**
 * Met en forme le texte brut d'une rubrique ANSM (indications ou posologie).
 *
 * Règles :
 * - les « · » et « • » deviennent des puces, ainsi que les « - » en début de ligne ;
 * - un « ; » suivi d'une majuscule coupe une nouvelle puce ;
 * - un libellé court suivi de « : » devient un sous-titre ;
 * - les marqueurs connus (« Prophylaxie », « Chez l'adulte », « Mode d'administration »…)
 *   deviennent des sous-titres quand ils sont suivis d'une majuscule ;
 * - le « Posologie » isolé en tête de rubrique est supprimé ;
 * - les espaces et sauts de ligne parasites sont normalisés.
 *
 * Aucun mot n'est supprimé : seuls les séparateurs et le libellé « Posologie »
 * de tête disparaissent.
 */
fun formaterRcp(texte: String): List<Bloc> {
    val pret = preparerRcp(texte)
    if (pret.isBlank()) return emptyList()

    val blocs = mutableListOf<Bloc>()
    pret.split("·").forEachIndexed { indexPart, partie ->
        val morceau = partie.trim()
        if (morceau.isEmpty()) return@forEachIndexed
        val sousSegments = SEPARATEUR_POINT_VIRGULE.split(morceau)
        sousSegments.forEachIndexed { indexSegment, brut ->
            val segment = brut.trim()
            if (segment.isEmpty()) return@forEachIndexed
            val (titres, reste) = analyserSegment(segment)
            if (titres.isNotEmpty()) {
                titres.forEach { blocs.add(Bloc.SousTitre(it)) }
                if (reste.isNotBlank()) blocs.add(Bloc.Paragraphe(reste))
            } else {
                val estPuce = indexPart > 0 || indexSegment > 0
                blocs.add(if (estPuce) Bloc.Puce(segment) else Bloc.Paragraphe(segment))
            }
        }
    }
    return blocs
}

private const val MAJUSCULES = "A-ZÀÂÄÉÈÊËÎÏÔÖÙÛÜÇ"

/** Libellés de sous-titres fréquents dans les RCP, quand ils sont suivis d'une majuscule. */
private val MARQUEURS_RCP = listOf(
    "Chez l'enfant de plus de 2 ans",
    "Population pédiatrique",
    "Insuffisance hépatique",
    "Insuffisance rénale",
    "Mode d'administration",
    "Chez l'adulte",
    "Sujet âgé",
    "Prophylaxie",
    "Traitement",
)

private val MARQUEUR_INTERNE = Regex(
    "(?<=\\s)(" +
        MARQUEURS_RCP.sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) } +
        ")\\b(?=\\s+[$MAJUSCULES])"
)

private val SEPARATEUR_POINT_VIRGULE = Regex("(?<=;)\\s+(?=[$MAJUSCULES])")

private val LIBELLE_COURT = Regex("^([^:]{2,60}):\\s*(.+)$")

private val PREFIXE_POSOLOGIE = Regex(
    "^Posologie\\b\\s*:?\\s*(?=[$MAJUSCULES])",
    RegexOption.IGNORE_CASE,
)

private fun preparerRcp(texte: String): String {
    var t = texte.replace("\r\n", "\n").replace('\r', '\n')
    // Les RCP utilisent l'apostrophe typographique : on l'unifie pour les règles.
    t = t.replace('’', '\'').replace('‘', '\'')
    // Tirets en début de ligne → puces.
    t = t.replace(Regex("(?m)^\\s*[-–—]\\s+"), "· ")
    // Tirets collés après une puce déjà présente.
    t = t.replace(Regex("([·•])\\s*[-–—]\\s+")) { "· " }
    t = t.replace('•', '·')
    // Espaces et sauts de ligne parasites.
    t = t.replace(Regex("\\s+"), " ").trim()
    // Sous-titres collés au texte, n'importe où dans le paragraphe.
    t = MARQUEUR_INTERNE.replace(t) { "· " + it.groupValues[1] }
    return t
}

private fun detecterSousTitre(segment: String): Pair<String, String>? {
    // « Posologie » en tête de rubrique : conservé dans le modèle, le rendu
    // évite seulement de répéter le titre de la carte.
    PREFIXE_POSOLOGIE.find(segment)?.let { trouve ->
        if (trouve.range.first == 0) {
            val reste = segment.substring(trouve.range.last + 1).trim()
            return "Posologie" to reste
        }
    }
    // Marqueurs connus d'abord : « Mode d'administration Etaler… ».
    for (marqueur in MARQUEURS_RCP.sortedByDescending { it.length }) {
        val regex = Regex(
            "^" + Regex.escape(marqueur) + "\\b\\s*:?\\s*(?=[$MAJUSCULES])"
        )
        val trouve = regex.find(segment)
        if (trouve != null && trouve.range.first == 0) {
            val reste = segment.substring(trouve.range.last + 1).trim()
            return marqueur to reste
        }
    }
    // Libellé court suivi de deux-points.
    LIBELLE_COURT.matchEntire(segment)?.let { correspondance ->
        val titre = correspondance.groupValues[1].trim()
        val reste = correspondance.groupValues[2].trim()
        if (titre.isNotEmpty() && reste.isNotEmpty()) return titre to reste
    }
    return null
}

/**
 * Enchaîne les sous-titres d'un même segment sans jamais retirer de texte :
 * « Posologie Attention : … » donne deux sous-titres et le paragraphe complet.
 */
private fun analyserSegment(segment: String): Pair<List<String>, String> {
    val titres = mutableListOf<String>()
    var reste = segment
    while (titres.size < 4) {
        val trouve = detecterSousTitre(reste) ?: break
        titres.add(trouve.first)
        reste = trouve.second.trim()
        if (reste.isBlank()) break
    }
    return titres to reste
}
