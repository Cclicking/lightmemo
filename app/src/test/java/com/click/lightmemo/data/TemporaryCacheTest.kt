package com.click.lightmemo.data

import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TemporaryCacheTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun automaticKeepsRecentFilesAndManualOnlyClearsManagedFiles() {
        val root = temp.root
        val now = System.currentTimeMillis()
        val cutoff = now - TimeUnit.DAYS.toMillis(7)
        val old = temp.newFolder("camera").resolve("capture.jpg").apply {
            writeText("abc")
            assertTrue(setLastModified(cutoff))
        }
        val fresh = temp.newFolder("target-plan").resolve("share.md").apply {
            writeText("a")
            assertTrue(setLastModified(cutoff + 1000))
        }
        temp.newFile("recognition-results.json").writeText("{}")
        val other = temp.newFolder("updates").resolve("app.apk").apply { writeText("keep") }
        assertEquals(6L, TemporaryCache.size(root))
        assertEquals(3L, TemporaryCache.clear(root, true, now))
        assertFalse(old.exists())
        assertTrue(fresh.exists())
        assertEquals(3L, TemporaryCache.clear(root))
        assertEquals(0L, TemporaryCache.size(root))
        assertTrue(other.exists())
    }
}
