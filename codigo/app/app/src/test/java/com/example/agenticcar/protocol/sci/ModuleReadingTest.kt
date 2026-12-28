package com.example.agenticcar.protocol.sci

import com.example.agenticcar.checkup.DtcTable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ModuleReadingTest {

    @Test
    fun codeList_dropsMarkersAndRefusesASpoiledSum() {
        fun whole(vararg b: Int) = b + (b.sum() and 0xFF)
        assertEquals(listOf(0x24, 0xC7), SciQuery.codeList(0x10, whole(0x10, 0x24, 0xC7, 0xFE)))
        assertEquals(emptyList<Int>(), SciQuery.codeList(0x10, whole(0x10, 0xFD, 0xFE)))
        assertNull(SciQuery.codeList(0x10, intArrayOf(0x10, 0x24, 0xFE, 0x00)))
        assertNull(SciQuery.codeList(0x10, intArrayOf(0x10)))
        assertNull("another command's answer", SciQuery.codeList(0x10, whole(0x2E, 0xFE)))
        assertEquals(listOf(0x24), SciQuery.pending(intArrayOf(0x11, 0x24, 0)))
        assertNull(SciQuery.pending(intArrayOf(0x11, 0x24)))
        assertEquals(200, SciQuery.figure(5, intArrayOf(0x14, 5, 200)))
        assertNull(SciQuery.figure(5, intArrayOf(0x14, 6, 200)))
    }

    private val good = ModuleReading(listOf(0x24), emptyList(), null, mapOf(0x05 to 218, 0x0A to 225), 91.0, 14.1)

    @Test
    fun figuresCountOnlyWhenTheCarConfirmsThem() {
        assertTrue(good.verified)
        assertFalse(good.copy(coolantC = 40.0).verified)
        assertFalse(good.copy(volts = 12.4).verified)
        assertFalse("nothing to compare with", good.copy(coolantC = null).verified)
        assertFalse(good.copy(values = mapOf(0x05 to 218)).verified)
    }

    @Test
    fun survivesBeingStored() {
        assertEquals(good, ModuleReading.decode(good.encode()))
        val none = ModuleReading(null, null, null, emptyMap())
        assertEquals(none, ModuleReading.decode(none.encode()))
        assertFalse(none.answered)
        assertEquals(none, ModuleReading.decode("lixo;=;14=zz:1,5"))
    }

    @Test
    fun trimIsSigned() {
        fun trim(raw: Int) = ModuleReading(null, null, null, mapOf(0x0E to raw)).value(0x0E)!!
        assertEquals(9.8, trim(50), 0.01)
        assertEquals(-0.2, trim(254), 0.1)
    }

    @Test
    fun everyPairedCodeIsExplained() {
        val missing = ModuleCodes.pairs.filter { DtcTable.describe(it).title.contains("sem explicação") }
        assertEquals(emptyList<String>(), missing)
        for (id in ModuleCodes.known) assertTrue(ModuleCodes.describe(id).checks.isNotEmpty())
    }
}
