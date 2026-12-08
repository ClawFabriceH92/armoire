package com.fabrice.armoire

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OrdonnanceParserTest {

    @Test
    fun `lit une ligne simple avec frequence et duree`() {
        val texte = """
            Ordonnance
            Dr Martin
            DOLIPRANE 1000 mg, comprimé
            1 comprimé 3 fois par jour pendant 5 jours
        """.trimIndent()

        val lignes = OrdonnanceParser.analyser(texte)
        assertEquals(1, lignes.size)
        val l = lignes.first()
        assertTrue(l.nom.contains("DOLIPRANE", ignoreCase = true))
        assertEquals("1 comprimé", l.quantite)
        assertEquals(listOf("08:00", "12:00", "19:00"), l.moments)
        assertEquals(5, l.jours)
    }

    @Test
    fun `lit les moments ecrits en clair`() {
        val texte = """
            AMOXICILLINE 500 mg, gélule
            1 gélule matin, midi et soir pendant 7 jours
        """.trimIndent()

        val l = OrdonnanceParser.analyser(texte).first()
        assertEquals(listOf("08:00", "12:00", "19:00"), l.moments)
        assertEquals(7, l.jours)
        assertEquals("1 gélule", l.quantite)
    }

    @Test
    fun `lit la notation matin midi soir chiffree`() {
        val texte = """
            KARDEGIC 75 mg, comprimé
            1-0-1 pendant 30 jours
        """.trimIndent()

        val l = OrdonnanceParser.analyser(texte).first()
        assertEquals(listOf("08:00", "19:00"), l.moments)
        assertEquals(30, l.jours)
    }

    @Test
    fun `n invente ni quantite ni duree absentes`() {
        val texte = """
            EFFERALGAN 500 mg, comprimé
            à prendre si douleur
        """.trimIndent()

        val l = OrdonnanceParser.analyser(texte).first()
        assertNull(l.quantite)
        assertNull(l.jours)
        assertTrue(l.moments.isEmpty())
    }

    @Test
    fun `separe deux medicaments et ignore les en-tetes`() {
        val texte = """
            ORDONNANCE
            Pharmacie Centrale
            DOLIPRANE 1000 mg, comprimé
            1 comprimé 2 fois par jour pendant 3 jours
            SPASFON 80 mg, comprimé
            1 comprimé matin et soir pendant 5 jours
        """.trimIndent()

        val lignes = OrdonnanceParser.analyser(texte)
        assertEquals(2, lignes.size)
        assertEquals(3, lignes[0].jours)
        assertEquals(listOf("08:00", "20:00"), lignes[0].moments)
        assertEquals(5, lignes[1].jours)
        assertEquals(listOf("08:00", "19:00"), lignes[1].moments)
    }

    @Test
    fun `garde un nom seul sans inventer de prise`() {
        val lignes = OrdonnanceParser.analyser("VENTOLINE 100 microgrammes suspension pour inhalation")
        assertEquals(1, lignes.size)
        assertTrue(lignes.first().nom.contains("VENTOLINE", ignoreCase = true))
        assertTrue(lignes.first().moments.isEmpty())
        assertNull(lignes.first().jours)
    }

    @Test
    fun `propose des heures pour une prise unique`() {
        val texte = """
            LEVOTHYROX 50 microgrammes, comprimé
            1 comprimé le matin à jeun pendant 30 jours
        """.trimIndent()

        val l = OrdonnanceParser.analyser(texte).first()
        assertEquals(listOf("08:00"), l.moments)
        assertEquals(30, l.jours)
    }
}
