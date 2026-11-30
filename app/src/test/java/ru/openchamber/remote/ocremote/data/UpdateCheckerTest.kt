package ru.openchamber.remote.ocremote.data

import org.junit.Test
import org.junit.Assert.*

/** Юнит-тесты для UpdateChecker.isNewer — сравнение версий. */
class UpdateCheckerTest {

    @Test
    fun `candidate newer than current`() {
        assertTrue(UpdateChecker.isNewer("1.1.0", "1.0.0"))
        assertTrue(UpdateChecker.isNewer("1.2.0", "1.1.9"))
        assertTrue(UpdateChecker.isNewer("2.0.0", "1.9.9"))
    }

    @Test
    fun `candidate equal to current`() {
        assertFalse(UpdateChecker.isNewer("1.0.0", "1.0.0"))
        assertFalse(UpdateChecker.isNewer("1.0.0", "1.0"))
    }

    @Test
    fun `candidate older than current`() {
        assertFalse(UpdateChecker.isNewer("0.9.0", "1.0.0"))
        assertFalse(UpdateChecker.isNewer("1.0.9", "1.1.0"))
    }

    @Test
    fun `strip leading v prefix`() {
        assertTrue(UpdateChecker.isNewer("v1.1.0", "1.0.0"))
        assertTrue(UpdateChecker.isNewer("V1.1.0", "1.0.0"))
        assertTrue(UpdateChecker.isNewer("v1.1.0", "v1.0.0"))
    }

    @Test
    fun `handle pre-release suffixes`() {
        // beta/rc считаются отдельными версиями
        assertTrue(UpdateChecker.isNewer("1.1.0-beta", "1.0.0"))
        assertFalse(UpdateChecker.isNewer("1.0.0-beta", "1.0.0"))
    }

    @Test
    fun `compare different length versions`() {
        assertTrue(UpdateChecker.isNewer("1.1.0", "1"))
        assertTrue(UpdateChecker.isNewer("1.0.1", "1.0"))
        assertFalse(UpdateChecker.isNewer("1.0", "1.0.1"))
    }

    @Test
    fun `null or empty components treated as zero`() {
        assertTrue(UpdateChecker.isNewer("1.0.0", "invalid"))
        assertTrue(UpdateChecker.isNewer("0.1.0", ""))
    }
}
