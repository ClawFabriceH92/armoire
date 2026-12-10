package com.fabrice.armoire

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Non-régression du suivi des comprimés : décrément, plancher, seuil d'alerte. */
class ComprimesTest {

    @Test
    fun `une prise decremente le restant`() {
        assertEquals(11, Comprimes.apresPrise(12))
        assertEquals(4, Comprimes.apresPrise(5))
    }

    @Test
    fun `le restant ne descend jamais sous zero`() {
        assertEquals(0, Comprimes.apresPrise(1))
        assertEquals(0, Comprimes.apresPrise(0))
    }

    @Test
    fun `un restant inconnu reste inconnu apres une prise`() {
        assertNull(Comprimes.apresPrise(null))
    }

    @Test
    fun `le seuil d alerte est inclusif a cinq`() {
        assertTrue(Comprimes.estFaible(5))
        assertTrue(Comprimes.estFaible(1))
        assertFalse(Comprimes.estFaible(6))
        assertFalse(Comprimes.estFaible(0))
        assertFalse(Comprimes.estFaible(null))
    }

    @Test
    fun `zero signifie boite vide et non stock faible`() {
        assertTrue(Comprimes.estVide(0))
        assertFalse(Comprimes.estVide(1))
        assertFalse(Comprimes.estVide(null))
    }

    @Test
    fun `les libelles sont lisibles et accordes`() {
        assertEquals("12 comprimés restants", Comprimes.libelle(12))
        assertEquals("1 comprimé restant", Comprimes.libelle(1))
        assertEquals("Boîte vide", Comprimes.libelle(0))
        assertNull(Comprimes.libelle(null))
    }

    @Test
    fun `la saisie vide ou invalide ne cree pas de stock`() {
        assertNull(Comprimes.depuisSaisie(""))
        assertNull(Comprimes.depuisSaisie("   "))
        assertNull(Comprimes.depuisSaisie("abc"))
        assertEquals(0, Comprimes.depuisSaisie("0"))
        assertEquals(24, Comprimes.depuisSaisie(" 24 "))
    }

    @Test
    fun `la saisie est filtree aux chiffres et bornee`() {
        assertEquals("12", Comprimes.filtrerSaisie("1a2"))
        assertEquals("1234", Comprimes.filtrerSaisie("12 34 567"))
    }
}
