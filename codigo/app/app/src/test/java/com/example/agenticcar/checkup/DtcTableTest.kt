package com.example.agenticcar.checkup

import org.junit.Assert.assertTrue
import org.junit.Test

class DtcTableTest {
    @Test
    fun everyCode_isWellFormedAndHasSomethingToCheck() {
        for (code in DtcTable.known) {
            assertTrue(code, Regex("[PCBU][0-3][0-9A-F]{3}").matches(code))
            assertTrue(code, DtcTable.describe(code).run { title.isNotBlank() && checks.isNotEmpty() })
        }
    }

    @Test
    fun unknownCode_saysSo() {
        assertTrue("sem explicação" in DtcTable.describe("P1999").title)
        assertTrue("sem explicação" in DtcTable.describe("U0100").title)
    }
}
