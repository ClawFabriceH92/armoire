package com.fabrice.armoire

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Reçoit les alarmes de rappel et les actions de la notification.
 * « J'ai pris » enregistre une prise sans ouvrir l'application.
 */
class RappelReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val boiteId = intent.getIntExtra(Rappels.EXTRA_BOITE_ID, -1)
        if (boiteId <= 0) return
        val nom = intent.getStringExtra(Rappels.EXTRA_NOM) ?: "Médicament"
        val cis = intent.getStringExtra(Rappels.EXTRA_CIS)
        val heure = intent.getStringExtra(Rappels.EXTRA_HEURE)
        val quantite = intent.getStringExtra(Rappels.EXTRA_QUANTITE)
        val jours = intent.getIntExtra(Rappels.EXTRA_JOURS, 0)
        val debut = intent.getStringExtra(Rappels.EXTRA_DEBUT)
        val heures = intent.getStringExtra(Rappels.EXTRA_HEURES)
            ?.split(",")
            ?.map { it.trim() }
            ?.filter { it.isNotBlank() }
            .orEmpty()

        when (action) {
            Rappels.ACTION_RAPPEL -> {
                // Vérifie que le rappel n'a pas été désactivé entre-temps.
                val resultat = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val magasin = store(context)
                        if (magasin.rappelActif(boiteId)) {
                            // Traitement terminé : on coupe le rappel au lieu de
                            // notifier une prise qui n'a plus lieu d'être.
                            val jour = Rappels.jourDeTraitement(debut)
                            if (jours > 0 && jour > jours) {
                                magasin.mettreAJourRappel(boiteId, heure, false)
                            } else {
                                if (!heure.isNullOrBlank()) {
                                    Rappels.programmerProchain(
                                        context, boiteId, heure, nom, cis, quantite, jours, debut, heures,
                                    )
                                }
                                Rappels.notifier(
                                    context, boiteId, nom, cis, heure, quantite, jours, debut, heures,
                                )
                            }
                        }
                    } catch (_: Exception) {
                        // Base indisponible : pas de notification fantôme.
                    } finally {
                        resultat.finish()
                    }
                }
            }

            Rappels.ACTION_PRIS -> {
                val resultat = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        store(context).enregistrerPrise(boiteId, cis)
                    } catch (_: Exception) {
                        // Boîte supprimée ou base indisponible : rien à faire.
                    } finally {
                        NotificationManagerCompat.from(context).cancel(boiteId)
                        resultat.finish()
                    }
                }
            }

            Rappels.ACTION_REPORTER -> {
                if (!heure.isNullOrBlank()) {
                    Rappels.reporter(
                        context, boiteId, heure, nom, cis, quantite, jours, debut, heures,
                    )
                }
                NotificationManagerCompat.from(context).cancel(boiteId)
            }
        }
    }

    private fun store(context: Context): LocalStore =
        (context.applicationContext as? ArmoireApp)?.store ?: LocalStore(context)
}
