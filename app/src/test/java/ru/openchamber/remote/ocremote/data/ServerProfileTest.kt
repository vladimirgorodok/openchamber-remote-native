package ru.openchamber.remote.ocremote.data

import org.junit.Test
import org.junit.Assert.*

/** Юнит-тесты для ServerProfile — нормализация URL и валидация. */
class ServerProfileTest {

    @Test
    fun `normalize adds http scheme`() {
        assertEquals("http://192.168.1.5:38189", ServerProfile.normalizeUrl("192.168.1.5"))
    }

    @Test
    fun `normalize does not override existing port`() {
        // Если уже есть порт — не перезаписываем его дефолтным
        assertEquals("http://192.168.1.5:3000", ServerProfile.normalizeUrl("192.168.1.5:3000"))
    }

    @Test
    fun `normalize preserves existing scheme`() {
        assertEquals("https://secure.host.com:443/path", ServerProfile.normalizeUrl("https://secure.host.com:443/path/"))
        assertEquals("http://10.0.0.1:3000", ServerProfile.normalizeUrl("http://10.0.0.1:3000"))
    }

    @Test
    fun `normalize trims trailing slash`() {
        assertEquals("http://192.168.1.5:38189", ServerProfile.normalizeUrl("http://192.168.1.5:38189///"))
    }

    @Test
    fun `normalize does not add port for https`() {
        val result = ServerProfile.normalizeUrl("https://secure.com")
        assertTrue(result.startsWith("https://secure.com"))
        assertFalse(result.contains(":38189"))
    }

    @Test
    fun `normalize handles whitespace and empty input`() {
        assertEquals("", ServerProfile.normalizeUrl("  "))
        assertEquals("", ServerProfile.normalizeUrl(""))
        assertEquals("http://192.168.1.5:38189", ServerProfile.normalizeUrl("  192.168.1.5  "))
    }

    @Test
    fun `looksValid returns true for valid inputs`() {
        assertTrue(ServerProfile.looksValid("192.168.1.5"))
        assertTrue(ServerProfile.looksValid("http://192.168.1.5:38189"))
        assertTrue(ServerProfile.looksValid("mytablet.local"))
    }

    @Test
    fun `looksValid returns false for empty or just scheme`() {
        assertFalse(ServerProfile.looksValid(""))
        assertFalse(ServerProfile.looksValid("   "))
        // "://" без хоста
        assertFalse(ServerProfile.looksValid("://"))
    }

    @Test
    fun `labelOf extracts host from URL`() {
        assertEquals("192.168.1.5:38189", ServerProfile.labelOf("http://192.168.1.5:38189"))
        assertEquals("tabletpc.local", ServerProfile.labelOf("http://tabletpc.local"))
    }
}
