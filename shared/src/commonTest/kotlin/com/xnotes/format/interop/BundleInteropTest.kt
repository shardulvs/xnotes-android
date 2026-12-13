package com.xnotes.format.interop

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BundleInteropTest {

    @Test
    fun theFixtureSetCoversEveryKindOfBundle() {
        val names = interopFixtureNames()
        val required = listOf(
            "note-ink-text-pages",
            "note-pdf-annotated",
            "note-layers",
            "canvas-ink-image",
            "canvas-mind-map",
        )
        for (r in required) assertTrue(names.any { it.startsWith("$r.") }, "missing fixture $r")
    }

    @Test
    fun androidBundlesDecodeToTheRecordedSummary() {
        for (name in bundleNames()) {
            val expected = interopFixture(summaryOf(name)).decodeToString().trimEnd()
            val actual = BundleInterop.summarize(name, interopFixture(name)).canonical().trimEnd()
            assertEquals(expected, actual, name)
        }
    }

    @Test
    fun aSaveWithoutEditsKeepsIdentityAndEveryEntrysContent() {
        for (name in bundleNames()) {
            val original = interopFixture(name)
            val before = BundleInterop.summarize(name, original)
            val resaved = BundleInterop.reencode(name, original)
            val after = BundleInterop.summarize(name, resaved)

            assertEquals(before.documentId, after.documentId, name)
            assertEquals(before.pageIds, after.pageIds, name)
            assertEquals(before.inkDigest, after.inkDigest, "$name: stroke samples must not be re-encoded")
            assertEquals(before.entryNames, after.entryNames, name)
            for (entry in before.entryNames) {
                if (entry in BundleInterop.VOLATILE_ENTRIES) continue
                assertEquals(before.entryContentCrc[entry], after.entryContentCrc[entry], "$name: entry $entry changed")
            }
        }
    }

    @Test
    fun volatileEntriesAreFewAndNamed() {
        assertTrue(BundleInterop.VOLATILE_ENTRIES.size <= 2, BundleInterop.VOLATILE_ENTRIES.toString())
    }

    @Test
    fun aResavedBundleIsReadableAgainOnTheSamePlatform() {
        for (name in bundleNames()) {
            val once = BundleInterop.reencode(name, interopFixture(name))
            val twice = BundleInterop.reencode(name, once)
            assertEquals(
                BundleInterop.summarize(name, once).canonical(),
                BundleInterop.summarize(name, twice).canonical(),
                name,
            )
        }
    }

    private fun bundleNames() = interopFixtureNames().filter { it.endsWith(".xnote") || it.endsWith(".xcanvas") }.sorted()

    private fun summaryOf(bundle: String) = bundle.substringBeforeLast('.') + ".summary.txt"
}

expect fun interopFixtureNames(): List<String>

expect fun interopFixture(name: String): ByteArray
