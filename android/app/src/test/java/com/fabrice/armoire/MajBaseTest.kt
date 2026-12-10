package com.fabrice.armoire

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Comparaison des dates de base (AAAA-MM-JJ) pour la mise à jour automatique. */
class MajBaseTest {

    @Test
    fun `une base distante plus recente est detectee`() {
        assertTrue(MajBase.basePlusRecente("2026-12-10", "2026-12-01"))
        assertTrue(MajBase.basePlusRecente("2026-12-10", "2025-12-31"))
    }

    @Test
    fun `une base identique ou plus ancienne ne declenche rien`() {
        assertFalse(MajBase.basePlusRecente("2026-12-10", "2026-12-10"))
        assertFalse(MajBase.basePlusRecente("2026-11-30", "2026-12-10"))
    }

    @Test
    fun `une date locale inconnue est remplacee`() {
        assertTrue(MajBase.basePlusRecente("2026-12-10", null))
        assertTrue(MajBase.basePlusRecente("2026-12-10", "  "))
    }

    @Test
    fun `un manifeste sans date ne declenche rien`() {
        assertFalse(MajBase.basePlusRecente(null, "2026-12-10"))
        assertFalse(MajBase.basePlusRecente("", "2026-12-10"))
    }
}
