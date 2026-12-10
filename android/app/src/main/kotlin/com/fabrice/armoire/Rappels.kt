package com.fabrice.armoire

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import java.util.Calendar

/**
 * Rappels de prise : alarmes exactes (ou inexactes en repli) + notification
 * avec actions « J'ai pris » et « Reporter 15 min ».
 */
object Rappels {

    const val CANAL_ID = "rappels_prise"
    const val ACTION_RAPPEL = "com.fabrice.armoire.action.RAPPEL"
    const val ACTION_PRIS = "com.fabrice.armoire.action.PRIS"
    const val ACTION_REPORTER = "com.fabrice.armoire.action.REPORTER"
    const val EXTRA_BOITE_ID = "boite_id"
    const val EXTRA_CIS = "cis"
    const val EXTRA_NOM = "nom"
    const val EXTRA_HEURE = "heure"
    const val EXTRA_QUANTITE = "quantite"
    const val EXTRA_JOURS = "jours"
    const val EXTRA_DEBUT = "debut"
    const val EXTRA_HEURES = "heures"

    private const val REPORTER_MINUTES = 15L
    private const val DECALAGE_PRIS = 100_000
    private const val DECALAGE_REPORTER = 200_000
    private const val DECALAGE_OUVERTURE = 300_000

    fun creerCanal(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val gestionnaire = context.getSystemService(NotificationManager::class.java) ?: return
        if (gestionnaire.getNotificationChannel(CANAL_ID) == null) {
            val canal = NotificationChannel(
                CANAL_ID,
                "Rappels de prise",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "Rappels quotidiens pour prendre un médicament de l'armoire."
            }
            gestionnaire.createNotificationChannel(canal)
        }
    }

    /**
     * Programme le prochain rappel : le premier créneau encore à venir parmi
     * les heures du traitement (08:00, 12:00, 19:00 par exemple). Une seule
     * alarme par boîte : après chaque prise, la chaîne passe au créneau suivant.
     */
    fun programmerProchain(
        context: Context,
        boiteId: Int,
        heure: String,
        nom: String,
        cis: String?,
        quantite: String? = null,
        jours: Int = 0,
        debut: String? = null,
        // Obligatoire, sans valeur par défaut : un appelant qui oublie les
        // heures d'un traitement multi-prises ne compile plus (cf. BootReceiver).
        heures: List<String>,
    ) {
        val liste = (if (heures.isEmpty()) listOf(heure) else heures)
            .map { it.trim() }
            .filter { Regex("^\\d{1,2}:\\d{2}$").matches(it) }
            .distinct()
            .sorted()
        if (liste.isEmpty()) return
        val prochain = liste.mapNotNull { h -> creneau(h)?.let { it to h } }.minByOrNull { it.first } ?: return
        programmerA(
            context, boiteId, prochain.first, prochain.second, nom, cis, quantite, jours, debut, liste,
        )
    }

    /** Prochain déclenchement pour une heure HH:MM (aujourd'hui, sinon demain). */
    private fun creneau(heure: String): Long? {
        val morceaux = heure.split(":")
        val h = morceaux.getOrNull(0)?.toIntOrNull() ?: return null
        val m = morceaux.getOrNull(1)?.toIntOrNull() ?: return null
        if (h !in 0..23 || m !in 0..59) return null
        val calendrier = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, h)
            set(Calendar.MINUTE, m)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (calendrier.timeInMillis <= System.currentTimeMillis()) {
            calendrier.add(Calendar.DAY_OF_YEAR, 1)
        }
        return calendrier.timeInMillis
    }

    /**
     * Remplace l'ancienne heure par la nouvelle dans la liste des prises.
     * Utilisé quand l'utilisateur modifie l'heure d'un traitement existant :
     * sans ce remplacement, la nouvelle heure n'entrait jamais dans une liste
     * déjà remplie et l'écran affichait une heure non programmée.
     */
    fun heuresApresModification(
        heures: List<String>,
        ancienne: String?,
        nouvelle: String,
    ): List<String> =
        (heures - ancienne.orEmpty())
            .plus(nouvelle)
            .distinct()
            .sorted()
            .ifEmpty { listOf(nouvelle) }

    fun reporter(
        context: Context,
        boiteId: Int,
        heure: String,
        nom: String,
        cis: String?,
        quantite: String? = null,
        jours: Int = 0,
        debut: String? = null,
        heures: List<String> = emptyList(),
    ) {
        programmerA(
            context,
            boiteId,
            System.currentTimeMillis() + REPORTER_MINUTES * 60_000,
            heure,
            nom,
            cis,
            quantite,
            jours,
            debut,
            heures,
        )
    }

    private fun programmerA(
        context: Context,
        boiteId: Int,
        declenchement: Long,
        heure: String,
        nom: String,
        cis: String?,
        quantite: String? = null,
        jours: Int = 0,
        debut: String? = null,
        heures: List<String> = emptyList(),
    ) {
        val gestionnaire = context.getSystemService(AlarmManager::class.java) ?: return
        val intention = intentionRappel(
            context, boiteId, heure, nom, cis, quantite, jours, debut, heures,
        )
        val pending = PendingIntent.getBroadcast(
            context,
            boiteId,
            intention,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                gestionnaire.canScheduleExactAlarms()
            ) {
                gestionnaire.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    declenchement,
                    pending,
                )
            } else {
                gestionnaire.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    declenchement,
                    pending,
                )
            }
        } catch (e: SecurityException) {
            gestionnaire.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                declenchement,
                pending,
            )
        }
    }

    fun annuler(context: Context, boiteId: Int) {
        val gestionnaire = context.getSystemService(AlarmManager::class.java)
        val intention = intentionRappel(context, boiteId, null, null, null)
        val pending = PendingIntent.getBroadcast(
            context,
            boiteId,
            intention,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        )
        if (pending != null) {
            gestionnaire?.cancel(pending)
            pending.cancel()
        }
        NotificationManagerCompat.from(context).cancel(boiteId)
    }

    private fun intentionRappel(
        context: Context,
        boiteId: Int,
        heure: String?,
        nom: String?,
        cis: String?,
        quantite: String? = null,
        jours: Int = 0,
        debut: String? = null,
        heures: List<String> = emptyList(),
    ): Intent = Intent(context, RappelReceiver::class.java).apply {
        action = ACTION_RAPPEL
        data = Uri.parse("armoire://rappel/$boiteId")
        putExtra(EXTRA_BOITE_ID, boiteId)
        if (heure != null) putExtra(EXTRA_HEURE, heure)
        if (nom != null) putExtra(EXTRA_NOM, nom)
        if (cis != null) putExtra(EXTRA_CIS, cis)
        if (!quantite.isNullOrBlank()) putExtra(EXTRA_QUANTITE, quantite)
        putExtra(EXTRA_JOURS, jours)
        if (!debut.isNullOrBlank()) putExtra(EXTRA_DEBUT, debut)
        if (heures.isNotEmpty()) putExtra(EXTRA_HEURES, heures.joinToString(","))
    }

    /** Jour du traitement (1 le premier jour), 0 si la date de début est inconnue. */
    fun jourDeTraitement(debut: String?): Int {
        if (debut.isNullOrBlank()) return 0
        return try {
            val premier = java.time.LocalDate.parse(debut.take(10))
            val ecart = java.time.temporal.ChronoUnit.DAYS.between(premier, java.time.LocalDate.now())
            (ecart + 1).toInt().coerceAtLeast(1)
        } catch (e: Exception) {
            0
        }
    }

    /** Version affichée sur l'écran verrouillé : ni nom, ni quantité, ni jour. */
    private fun notificationPublique(
        context: Context,
        ouverture: PendingIntent,
    ): android.app.Notification =
        NotificationCompat.Builder(context, CANAL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Rappel de prise")
            .setContentText("Ouvre l'application pour voir le détail.")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setContentIntent(ouverture)
            .build()

    fun notifier(
        context: Context,
        boiteId: Int,
        nom: String,
        cis: String?,
        heure: String?,
        quantite: String? = null,
        jours: Int = 0,
        debut: String? = null,
        heures: List<String> = emptyList(),
    ) {
        creerCanal(context)
        val ouverture = PendingIntent.getActivity(
            context,
            boiteId + DECALAGE_OUVERTURE,
            Intent(context, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val pris = PendingIntent.getBroadcast(
            context,
            boiteId + DECALAGE_PRIS,
            Intent(context, RappelReceiver::class.java).apply {
                action = ACTION_PRIS
                data = Uri.parse("armoire://prise/$boiteId")
                putExtra(EXTRA_BOITE_ID, boiteId)
                putExtra(EXTRA_CIS, cis)
                putExtra(EXTRA_NOM, nom)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val reporter = PendingIntent.getBroadcast(
            context,
            boiteId + DECALAGE_REPORTER,
            Intent(context, RappelReceiver::class.java).apply {
                action = ACTION_REPORTER
                data = Uri.parse("armoire://reporter/$boiteId")
                putExtra(EXTRA_BOITE_ID, boiteId)
                putExtra(EXTRA_CIS, cis)
                putExtra(EXTRA_NOM, nom)
                putExtra(EXTRA_HEURE, heure ?: "08:00")
                if (!quantite.isNullOrBlank()) putExtra(EXTRA_QUANTITE, quantite)
                putExtra(EXTRA_JOURS, jours)
                if (!debut.isNullOrBlank()) putExtra(EXTRA_DEBUT, debut)
                if (heures.isNotEmpty()) putExtra(EXTRA_HEURES, heures.joinToString(","))
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        // Ce que la notification doit dire sans ouvrir l'app : le nom, la
        // quantité à prendre et où on en est dans la durée du traitement.
        val jour = jourDeTraitement(debut)
        val detail = buildString {
            if (!quantite.isNullOrBlank()) append(quantite)
            if (jours > 0 && jour > 0) {
                if (isNotEmpty()) append(" · ")
                append("jour $jour/$jours")
            }
        }
        val notification = NotificationCompat.Builder(context, CANAL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(nom)
            .setContentText(detail.ifBlank { "C'est l'heure de la prise" })
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(
                    nom + if (detail.isBlank()) "" else "\n$detail",
                ),
            )
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(ouverture)
            // Le nom du médicament révèle une pathologie : sur l'écran
            // verrouillé, on n'affiche qu'un libellé neutre.
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(notificationPublique(context, ouverture))
            .addAction(0, "J'ai pris", pris)
            .addAction(0, "Reporter 15 min", reporter)
            .build()

        try {
            NotificationManagerCompat.from(context).notify(boiteId, notification)
        } catch (e: SecurityException) {
            // Permission POST_NOTIFICATIONS refusée : aucun crash.
        }
    }
}
