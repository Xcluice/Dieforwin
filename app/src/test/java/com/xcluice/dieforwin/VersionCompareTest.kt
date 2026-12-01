package com.xcluice.dieforwin

import com.xcluice.dieforwin.ui.isNewerVersion
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VersionCompareTest {
    @Test fun newerPatch() = assertTrue(isNewerVersion("1.1.2", "1.1.1"))
    @Test fun newerMinorBeatsPatch() = assertTrue(isNewerVersion("1.2.0", "1.1.9"))
    @Test fun sameVersionIsNotNewer() = assertFalse(isNewerVersion("1.1.1", "1.1.1"))
    @Test fun olderIsNotNewer() = assertFalse(isNewerVersion("1.0.9", "1.1.0"))
    @Test fun missingSegmentsCountAsZero() {
        assertFalse(isNewerVersion("1.1", "1.1.0"))
        assertTrue(isNewerVersion("1.1.1", "1.1"))
    }
    @Test fun garbageNeverCrashes() = assertFalse(isNewerVersion("abc", "1.0.0"))
}
