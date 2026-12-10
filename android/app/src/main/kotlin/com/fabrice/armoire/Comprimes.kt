package com.fabrice.armoire

/**
 * Logique pure du suivi des comprimés restants d'une boîte.
 *
 * Volontairement sans dépendance Android : le décrément, le plancher à zéro et
 * le seuil d'alerte sont testés en JVM. Un stock inconnu (`null`) n'est jamais
 * transformé en zéro : l'application ne fabrique pas une donnée qu'elle n'a pas.
 */
object Comprimes {

    /** En dessous ou à ce niveau, l'armoire signale discrètement le stock bas. */
    const val SEUIL_ALERTE = 5

    /** Restant après une prise, sans jamais descendre sous zéro. */
    fun apresPrise(restants: Int?): Int? = restants?.let { (it - 1).coerceAtLeast(0) }

    fun estVide(restants: Int?): Boolean = restants != null && restants <= 0

    /** Vrai entre 1 et [SEUIL_ALERTE] inclus. Un stock vide a son propre libellé. */
    fun estFaible(restants: Int?): Boolean =
        restants != null && restants in 1..SEUIL_ALERTE

    /** Saisie utilisateur → entier positif, ou null si le champ est vide/invalide. */
    fun depuisSaisie(saisie: String?): Int? =
        saisie?.trim()?.takeIf { it.isNotEmpty() }?.toIntOrNull()?.takeIf { it >= 0 }

    /** Filtre de frappe : chiffres seulement, longueur bornée. */
    fun filtrerSaisie(saisie: String): String = saisie.filter { it.isDigit() }.take(4)

    /** « 12 comprimés restants », « 1 comprimé restant », « Boîte vide ». */
    fun libelle(restants: Int?): String? = when {
        restants == null -> null
        restants <= 0 -> "Boîte vide"
        restants == 1 -> "1 comprimé restant"
        else -> "$restants comprimés restants"
    }
}
