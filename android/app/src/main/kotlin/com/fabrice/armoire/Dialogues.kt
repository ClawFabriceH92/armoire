package com.fabrice.armoire

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.util.Calendar
import java.util.Locale

/**
 * Sélecteur mois / année (deux menus), au lieu d'un DatePicker qui imposerait
 * un jour inutile pour une péremption de boîte.
 */
@Composable
private fun SelecteurMoisAnnee(
    mois: Int,
    annee: Int,
    actif: Boolean,
    onMois: (Int) -> Unit,
    onAnnee: (Int) -> Unit,
) {
    var menuMois by remember { mutableStateOf(false) }
    var menuAnnee by remember { mutableStateOf(false) }
    val nomsMois = listOf(
        "Janvier", "Février", "Mars", "Avril", "Mai", "Juin",
        "Juillet", "Août", "Septembre", "Octobre", "Novembre", "Décembre",
    )
    val anneeCourante = remember { Calendar.getInstance().get(Calendar.YEAR) }
    val annees = (anneeCourante..anneeCourante + 10).toList()

    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Box(Modifier.weight(1f)) {
            OutlinedButton(
                onClick = { menuMois = true },
                enabled = actif,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(nomsMois[mois - 1], modifier = Modifier.weight(1f))
                Icon(Icons.Filled.ArrowDropDown, contentDescription = null)
            }
            DropdownMenu(expanded = menuMois, onDismissRequest = { menuMois = false }) {
                nomsMois.forEachIndexed { index, nom ->
                    DropdownMenuItem(
                        text = { Text(nom) },
                        onClick = {
                            onMois(index + 1)
                            menuMois = false
                        },
                    )
                }
            }
        }
        Box(Modifier.weight(0.7f)) {
            OutlinedButton(
                onClick = { menuAnnee = true },
                enabled = actif,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(annee.toString(), modifier = Modifier.weight(1f))
                Icon(Icons.Filled.ArrowDropDown, contentDescription = null)
            }
            DropdownMenu(expanded = menuAnnee, onDismissRequest = { menuAnnee = false }) {
                annees.forEach { an ->
                    DropdownMenuItem(
                        text = { Text(an.toString()) },
                        onClick = {
                            onAnnee(an)
                            menuAnnee = false
                        },
                    )
                }
            }
        }
    }
}

/** Date de péremption seule, pour un produit Open Food Facts. */
@Composable
fun DialoguePeremptionProduit(
    enCours: Boolean,
    erreur: String?,
    onAnnuler: () -> Unit,
    onValider: (String) -> Unit,
) {
    val calendrier = remember { Calendar.getInstance() }
    var mois by remember { mutableIntStateOf(calendrier.get(Calendar.MONTH) + 1) }
    var annee by remember { mutableIntStateOf(calendrier.get(Calendar.YEAR) + 2) }
    val peremption = String.format(Locale.US, "%04d-%02d", annee, mois)

    AlertDialog(
        onDismissRequest = { if (!enCours) onAnnuler() },
        title = { Text("Date de péremption") },
        text = {
            Column {
                Text(
                    "Choisis le mois et l'année indiqués sur le produit.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(16.dp))
                SelecteurMoisAnnee(
                    mois = mois,
                    annee = annee,
                    actif = !enCours,
                    onMois = { mois = it },
                    onAnnee = { annee = it },
                )
                Spacer(Modifier.height(14.dp))
                Text(
                    "Péremption retenue : ${formaterPeremption(peremption)}",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                if (erreur != null) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        erreur,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = { onValider(peremption) }, enabled = !enCours) {
                if (enCours) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                }
                Text(if (enCours) "Ajout…" else "Ajouter")
            }
        },
        dismissButton = {
            TextButton(onClick = onAnnuler, enabled = !enCours) { Text("Annuler") }
        },
    )
}

/**
 * Ajout manuel : nom obligatoire, code-barres facultatif, péremption obligatoire.
 * Utilisé depuis l'écran Armoire et depuis le repli « produit non référencé ».
 */
@Composable
fun DialogueAjoutManuel(
    titre: String,
    codeInitial: String?,
    codeModifiable: Boolean,
    enCours: Boolean,
    erreur: String?,
    onAnnuler: () -> Unit,
    onValider: (nom: String, code: String?, peremption: String) -> Unit,
) {
    val calendrier = remember { Calendar.getInstance() }
    var nom by remember { mutableStateOf("") }
    var code by remember { mutableStateOf(codeInitial.orEmpty()) }
    var mois by remember { mutableIntStateOf(calendrier.get(Calendar.MONTH) + 1) }
    var annee by remember { mutableIntStateOf(calendrier.get(Calendar.YEAR) + 2) }
    val peremption = String.format(Locale.US, "%04d-%02d", annee, mois)

    AlertDialog(
        onDismissRequest = { if (!enCours) onAnnuler() },
        title = { Text(titre) },
        text = {
            Column {
                OutlinedTextField(
                    value = nom,
                    onValueChange = { nom = it },
                    label = { Text("Nom du produit") },
                    placeholder = { Text("Ex. Omegabiane Omega 3-6-9") },
                    singleLine = true,
                    enabled = !enCours,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                if (codeModifiable) {
                    OutlinedTextField(
                        value = code,
                        onValueChange = { saisie ->
                            code = saisie.filter { it.isDigit() }.take(14)
                        },
                        label = { Text("Code-barres (facultatif)") },
                        singleLine = true,
                        enabled = !enCours,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else if (!code.isNullOrBlank()) {
                    Text(
                        "Code-barres : $code",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    "Date de péremption",
                    style = MaterialTheme.typography.titleMedium,
                )
                Spacer(Modifier.height(8.dp))
                SelecteurMoisAnnee(
                    mois = mois,
                    annee = annee,
                    actif = !enCours,
                    onMois = { mois = it },
                    onAnnee = { annee = it },
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    "Péremption retenue : ${formaterPeremption(peremption)}",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                if (erreur != null) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        erreur,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onValider(
                        nom.trim(),
                        code.filter { it.isDigit() }.takeIf { it.isNotBlank() },
                        peremption,
                    )
                },
                enabled = !enCours && nom.isNotBlank(),
            ) {
                if (enCours) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                }
                Text(if (enCours) "Ajout…" else "Ajouter")
            }
        },
        dismissButton = {
            TextButton(onClick = onAnnuler, enabled = !enCours) { Text("Annuler") }
        },
    )
}
/**
 * Correction manuelle du stock restant. Un champ vide remet le stock en
 * « inconnu » : l'application ne remplace pas une absence de donnée par zéro.
 */
@Composable
fun DialogueStock(
    titre: String,
    restantsActuels: Int?,
    enCours: Boolean,
    erreur: String?,
    onAnnuler: () -> Unit,
    onValider: (Int?) -> Unit,
) {
    var saisie by remember { mutableStateOf(restantsActuels?.toString().orEmpty()) }

    AlertDialog(
        onDismissRequest = { if (!enCours) onAnnuler() },
        title = { Text(titre) },
        text = {
            Column {
                Text(
                    "Indique ce qu'il reste dans la boîte. Laisse vide pour ne plus " +
                        "suivre le stock.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = saisie,
                    onValueChange = { saisie = Comprimes.filtrerSaisie(it) },
                    label = { Text("Nombre de comprimés restants") },
                    singleLine = true,
                    enabled = !enCours,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (erreur != null) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        erreur,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onValider(Comprimes.depuisSaisie(saisie)) },
                enabled = !enCours,
            ) {
                if (enCours) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                }
                Text("Enregistrer")
            }
        },
        dismissButton = {
            TextButton(onClick = onAnnuler, enabled = !enCours) { Text("Annuler") }
        },
    )
}
