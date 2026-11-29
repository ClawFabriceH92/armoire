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

    /** Programme le prochain rappel quotidien à l'heure demandée (HH:MM). */
    fun programmerProchain(
        context: Context,
        boiteId: Int,
        heure: String,
        nom: String,
        cis: String?,
    ) {
        val morceaux = heure.split(":")
        val h = morceaux.getOrNull(0)?.toIntOrNull() ?: return
        val m = morceaux.getOrNull(1)?.toIntOrNull() ?: return
        if (h !in 0..23 || m !in 0..59) return

        val calendrier = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, h)
            set(Calendar.MINUTE, m)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (calendrier.timeInMillis <= System.currentTimeMillis()) {
            calendrier.add(Calendar.DAY_OF_YEAR, 1)
        }
        programmerA(context, boiteId, calendrier.timeInMillis, heure, nom, cis)
    }

    fun reporter(
        context: Context,
        boiteId: Int,
        heure: String,
        nom: String,
        cis: String?,
    ) {
        programmerA(
            context,
            boiteId,
            System.currentTimeMillis() + REPORTER_MINUTES * 60_000,
            heure,
            nom,
            cis,
        )
    }

    private fun programmerA(
        context: Context,
        boiteId: Int,
        declenchement: Long,
        heure: String,
        nom: String,
        cis: String?,
    ) {
        val gestionnaire = context.getSystemService(AlarmManager::class.java) ?: return
        val intention = intentionRappel(context, boiteId, heure, nom, cis)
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
    ): Intent = Intent(context, RappelReceiver::class.java).apply {
        action = ACTION_RAPPEL
        data = Uri.parse("armoire://rappel/$boiteId")
        putExtra(EXTRA_BOITE_ID, boiteId)
        if (heure != null) putExtra(EXTRA_HEURE, heure)
        if (nom != null) putExtra(EXTRA_NOM, nom)
        if (cis != null) putExtra(EXTRA_CIS, cis)
    }

    fun notifier(context: Context, boiteId: Int, nom: String, cis: String?, heure: String?) {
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
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = NotificationCompat.Builder(context, CANAL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Il est l'heure de prendre")
            .setContentText(nom)
            .setStyle(NotificationCompat.BigTextStyle().bigText(nom))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(ouverture)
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
