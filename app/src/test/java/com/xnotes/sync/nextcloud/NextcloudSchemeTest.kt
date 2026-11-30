package com.xnotes.sync.nextcloud

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NextcloudSchemeTest {
    @Test
    fun httpsOnlyRefusesHttpEvenOnHomeNetwork() {
        assertFalse(NextcloudService.schemeAllowed("http://192.168.1.5", httpsOnly = true))
        assertFalse(NextcloudService.schemeAllowed("http://cloud.example.com", httpsOnly = true))
        assertTrue(NextcloudService.schemeAllowed("https://cloud.example.com", httpsOnly = true))
    }

    @Test
    fun httpAllowedWhenHttpsOnlyIsOff() {
        assertTrue(NextcloudService.schemeAllowed("http://cloud.example.com", httpsOnly = false))
    }
}
