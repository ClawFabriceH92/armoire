package com.fabrice.armoire

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Format stocké en base (heure locale, seconde près). */
private const val FORMAT_BASE = "yyyy-MM-dd HH:mm:ss"

private fun analyser(prisLe: String): Date? = runCatching {
    SimpleDateFormat(FORMAT_BASE, Locale.US).parse(prisLe)
}.getOrNull()

/** « aujourd'hui à 08:12 », « hier à 21:05 », « il y a 3 h »… */
fun formaterMoment(prisLe: String?): String {
    if (prisLe.isNullOrBlank()) return ""
    val date = analyser(prisLe) ?: return prisLe
    val maintenant = Date()
    val ecart = maintenant.time - date.time

    if (ecart in 0 until 60_000L) return "à l'instant"
    if (ecart in 60_000L until 3_600_000L) {
        val minutes = (ecart / 60_000L).coerceAtLeast(1)
        return "il y a $minutes min"
    }
    if (ecart in 3_600_000L until 6 * 3_600_000L) {
        val heures = ecart / 3_600_000L
        return "il y a $heures h"
    }

    val jourPrise = Calendar.getInstance().apply { time = date }
    val jourCourant = Calendar.getInstance().apply { time = maintenant }
    val heure = SimpleDateFormat("HH:mm", Locale.FRANCE).format(date)

    val memeJour = jourPrise.get(Calendar.YEAR) == jourCourant.get(Calendar.YEAR) &&
        jourPrise.get(Calendar.DAY_OF_YEAR) == jourCourant.get(Calendar.DAY_OF_YEAR)
    if (memeJour) return "aujourd'hui à $heure"

    val hier = Calendar.getInstance().apply {
        time = maintenant
        add(Calendar.DAY_OF_YEAR, -1)
    }
    val etaitHier = jourPrise.get(Calendar.YEAR) == hier.get(Calendar.YEAR) &&
        jourPrise.get(Calendar.DAY_OF_YEAR) == hier.get(Calendar.DAY_OF_YEAR)
    if (etaitHier) return "hier à $heure"

    return "le " + SimpleDateFormat("dd/MM/yyyy 'à' HH:mm", Locale.FRANCE).format(date)
}

fun formaterDernierePrise(prisLe: String?): String? =
    if (prisLe.isNullOrBlank()) null else "Dernière prise : ${formaterMoment(prisLe)}"

fun formaterPrisesSemaine(nombre: Int): String =
    "$nombre prise${if (nombre > 1) "s" else ""} cette semaine"
