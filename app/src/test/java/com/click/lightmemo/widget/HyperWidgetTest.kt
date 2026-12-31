package com.click.lightmemo.widget

import org.junit.Assert.*
import org.junit.Test

class HyperWidgetTest {
    @Test fun providersAreDistinct() {
        val providers = WidgetKind.entries.flatMap { listOf(it.provider, it.hyperProvider) }
        assertEquals(8, providers.toSet().size)
    }

    @Test fun permissionReturnNeverReopensSettings() {
        assertEquals(InstallStep.MANUAL, installStep(false, true, false))
        assertEquals(InstallStep.SETTINGS, installStep(true, false, false))
        assertEquals(InstallStep.MANUAL, installStep(true, false, true))
        assertEquals(InstallStep.MANUAL, installStep(true, null, true))
        assertEquals(InstallStep.SEND, installStep(true, true, true))
        assertEquals(InstallStep.SEND, installStep(true, true, false))
    }

    @Test fun deletionAndReorderingAreNotInstallations() {
        val before = setOf(2, 4)
        assertFalse(hasNewWidget(before, intArrayOf(4, 2)))
        assertFalse(hasNewWidget(before, intArrayOf(2)))
        assertTrue(hasNewWidget(before, intArrayOf(2, 5)))
    }
}
