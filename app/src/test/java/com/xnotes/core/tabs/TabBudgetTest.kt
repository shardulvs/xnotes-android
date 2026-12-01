package com.xnotes.core.tabs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TabBudgetTest {

    private val mb = 1L shl 20

    @Test fun automaticIsAQuarterOfTheHeap() {
        assertEquals(128 * mb, TabBudget.automatic(512 * mb))
        assertEquals(256, TabBudget.maxMb(512 * mb))
        assertEquals(TabBudget.MIN_MB, TabBudget.maxMb(16 * mb))
    }

    @Test fun unloadsTheLeastRecentUntilTheRestFit() {
        val sizes = mapOf(1L to 60 * mb, 2L to 50 * mb, 3L to 40 * mb)
        val pick = TabBudget.unload(listOf(1L, 2L, 3L), { sizes.getValue(it) }, 100 * mb, { false }, { false })
        assertEquals(listOf(1L), pick.unload)
        assertNull(pick.ask)
    }

    @Test fun skipsWhatMustStayAndStopsToAsk() {
        val sizes = mapOf(1L to 60 * mb, 2L to 50 * mb, 3L to 40 * mb)
        val pick = TabBudget.unload(listOf(1L, 2L, 3L), { sizes.getValue(it) }, 50 * mb, { it == 1L }, { it == 3L })
        assertEquals(listOf(2L), pick.unload)
        assertEquals(3L, pick.ask)
    }
}
