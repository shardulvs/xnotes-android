package com.xnotes.sync

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class SettingsMergeTest {
    private fun j(s: String) = JSONObject(s)

    @Test fun aNewDeviceTakesTheCloudSettings() {
        val out = SettingsSync.mergeSettings(null, j("""{"theme":"light","prefs":{"pen":1}}"""), j("""{"theme":"dark","prefs":{"pen":3}}"""))
        assertEquals("dark", out.getString("theme"))
        assertEquals(3, out.getJSONObject("prefs").getInt("pen"))
    }

    @Test fun eachKeyTakesTheSideThatChanged() {
        val base = j("""{"theme":"light","prefs":{"pen":1,"eraser":1}}""")
        val local = j("""{"theme":"light","prefs":{"pen":2,"eraser":1}}""")
        val remote = j("""{"theme":"dark","prefs":{"pen":1,"eraser":5}}""")
        val out = SettingsSync.mergeSettings(base, local, remote)
        assertEquals("dark", out.getString("theme"))
        assertEquals(2, out.getJSONObject("prefs").getInt("pen"))
        assertEquals(5, out.getJSONObject("prefs").getInt("eraser"))
    }

    @Test fun keysOnlyOnOneSideAreKept() {
        val out = SettingsSync.mergeSettings(j("{}"), j("""{"a":1}"""), j("""{"b":2}"""))
        assertEquals(1, out.getInt("a"))
        assertEquals(2, out.getInt("b"))
    }

    @Test fun keyOrderIsNoChange() {
        val base = j("""{"o":{"x":1,"y":2}}""")
        val local = j("""{"o":{"y":2,"x":1}}""")
        val out = SettingsSync.mergeSettings(base, local, j("""{"o":{"x":9,"y":9}}"""))
        assertEquals(9, out.getJSONObject("o").getInt("x"))
    }
}
