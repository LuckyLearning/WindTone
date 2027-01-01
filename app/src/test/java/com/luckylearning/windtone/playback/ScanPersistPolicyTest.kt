package com.luckylearning.windtone.playback

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScanPersistPolicyTest {

    @Test
    fun autoEmptyScanKeepsExistingLibrary() {
        assertTrue(
            ScanPersistPolicy.shouldKeepLibraryOnEmptyScan(
                autoScan = true,
                scannedCount = 0,
                previousVisibleLocalCount = 12,
            ),
        )
    }

    @Test
    fun manualEmptyScanStillClears() {
        assertFalse(
            ScanPersistPolicy.shouldKeepLibraryOnEmptyScan(
                autoScan = false,
                scannedCount = 0,
                previousVisibleLocalCount = 12,
            ),
        )
    }

    @Test
    fun firstInstallEmptyScanDoesNotKeep() {
        assertFalse(
            ScanPersistPolicy.shouldKeepLibraryOnEmptyScan(
                autoScan = true,
                scannedCount = 0,
                previousVisibleLocalCount = 0,
            ),
        )
    }
}
