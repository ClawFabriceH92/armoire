package com.fabrice.armoire

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Reprogramme tous les rappels actifs après un redémarrage du téléphone. */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != "android.intent.action.QUICKBOOT_POWERON"
        ) {
            return
        }

        val resultat = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val store = (context.applicationContext as? ArmoireApp)?.store
                    ?: LocalStore(context)
                store.rappelsActifs().forEach { boite ->
                    val heure = boite.rappelHeure ?: return@forEach
                    Rappels.programmerProchain(
                        context,
                        boite.id,
                        heure,
                        boite.denomination,
                        boite.cis,
                        boite.rappelQuantite,
                        boite.rappelJours,
                        boite.rappelDebut,
                        boite.rappelHeures,
                    )
                }
            } catch (_: Exception) {
                // Au pire, les rappels seront reprogrammés au prochain lancement.
            } finally {
                resultat.finish()
            }
        }
    }
}
