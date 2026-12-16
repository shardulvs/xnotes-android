package com.xnotes.core.tabs

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TabPickupTest {
    @Test
    fun sidewaysAndUpwardDragsPickUp() {
        assertTrue(TabPickup.plainDragPicksUp(12f, 0f))
        assertTrue(TabPickup.plainDragPicksUp(-12f, 3f))
        assertTrue(TabPickup.plainDragPicksUp(0f, -12f))
        assertTrue(TabPickup.plainDragPicksUp(8f, 8f))
    }

    @Test
    fun downwardDragsDoNot() {
        assertFalse(TabPickup.plainDragPicksUp(0f, 12f))
        assertFalse(TabPickup.plainDragPicksUp(-5f, 11f))
        assertFalse(TabPickup.plainDragPicksUp(8f, 8.5f))
    }
}
