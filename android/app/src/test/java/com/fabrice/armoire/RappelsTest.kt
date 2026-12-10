package com.fabrice.armoire

import org.junit.Assert.assertEquals
import org.junit.Test

/** Non-régression du bug « modifier l'heure n'avait aucun effet » (P0). */
class RappelsTest {

    @Test
    fun `modifier une heure remplace l ancienne dans la liste`() {
        assertEquals(
            listOf("09:00", "19:00"),
            Rappels.heuresApresModification(
                heures = listOf("08:00", "19:00"),
                ancienne = "08:00",
                nouvelle = "09:00",
            ),
        )
    }

    @Test
    fun `choisir une heure deja presente ne cree pas de doublon`() {
        assertEquals(
            listOf("19:00"),
            Rappels.heuresApresModification(listOf("08:00", "19:00"), "08:00", "19:00"),
        )
    }

    @Test
    fun `une liste vide donne une seule heure`() {
        assertEquals(
            listOf("12:00"),
            Rappels.heuresApresModification(emptyList(), null, "12:00"),
        )
    }

    @Test
    fun `les heures restent triees`() {
        assertEquals(
            listOf("07:30", "19:00"),
            Rappels.heuresApresModification(listOf("12:00", "19:00"), "12:00", "07:30"),
        )
    }
}
