package com.sendro.share

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateCheckerTest {
    @Test
    fun newerPatchVersionIsDetected() {
        assertTrue(AppUpdateChecker.isNewerVersion("0.1.148", "0.1.147"))
    }

    @Test
    fun newerMinorAndMajorVersionsAreDetected() {
        assertTrue(AppUpdateChecker.isNewerVersion("0.2.0", "0.1.99"))
        assertTrue(AppUpdateChecker.isNewerVersion("1.0.0", "0.9.99"))
    }

    @Test
    fun sameOrOlderVersionDoesNotTriggerUpdate() {
        assertFalse(AppUpdateChecker.isNewerVersion("0.1.147", "0.1.147"))
        assertFalse(AppUpdateChecker.isNewerVersion("0.1.146", "0.1.147"))
    }

    @Test
    fun versionTagPrefixAndDevelopmentSuffixAreSupported() {
        assertTrue(AppUpdateChecker.isNewerVersion("v0.1.148", "0.1.147-dev"))
    }

    @Test
    fun stableReleaseIsNewerThanSameNumberDevelopmentBuild() {
        assertTrue(AppUpdateChecker.isNewerVersion("0.1.0", "0.1.0-dev"))
        assertFalse(AppUpdateChecker.isNewerVersion("0.1.0-dev", "0.1.0"))
    }

    @Test
    fun buildMetadataDoesNotChangeVersionOrdering() {
        assertFalse(AppUpdateChecker.isNewerVersion("0.1.148+build.2", "0.1.148+build.1"))
    }

    @Test
    fun invalidVersionDoesNotTriggerUpdate() {
        assertFalse(AppUpdateChecker.isNewerVersion("sendro-latest", "0.1.147"))
        assertFalse(AppUpdateChecker.isNewerVersion("0.1", "0.1.147"))
    }
}
