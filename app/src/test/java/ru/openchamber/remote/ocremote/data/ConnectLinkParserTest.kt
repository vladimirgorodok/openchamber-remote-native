package ru.openchamber.remote.ocremote.data

import java.util.Base64
import org.junit.Test
import org.junit.Assert.*

/** Юнит-тесты для ConnectLinkParser — разбор QR-ссылок, без Android API. */
class ConnectLinkParserTest {

    @Test
    fun `parse openchamber v2 base64 payload`() {
        val json = """{"serverUrl":"http://192.168.1.5:38189","label":"Tablet"}"""
        val b64 = Base64.getUrlEncoder().encodeToString(json.toByteArray(Charsets.UTF_8))
        val qr = "openchamber://connect?v=2&p=$b64"

        val link = ConnectLinkParser.parse(qr)
        assertNotNull(link)
        assertEquals("http://192.168.1.5:38189", link?.serverUrl)
        assertEquals("Tablet", link?.label)
    }

    @Test
    fun `parse old server parameter`() {
        val qr = "openchamber://connect?server=http%3A%2F%2F192.168.1.5%3A38189&label=MyTablet"
        val link = ConnectLinkParser.parse(qr)
        assertEquals("http://192.168.1.5:38189", link?.serverUrl)
        assertEquals("MyTablet", link?.label)
    }

    @Test
    fun `parse old host and port parameters`() {
        val qr = "openchamber://connect?host=192.168.1.5&port=38189"
        val link = ConnectLinkParser.parse(qr)
        assertEquals("http://192.168.1.5:38189", link?.serverUrl)
    }

    @Test
    fun `parse plain http URL in text`() {
        val text = "Check out http://192.168.1.5:38189 for OpenChamber!"
        val link = ConnectLinkParser.parse(text)
        assertEquals("http://192.168.1.5:38189", link?.serverUrl)
    }

    @Test
    fun `parse short host port format`() {
        val text = "192.168.1.5:38189"
        val link = ConnectLinkParser.parse(text)
        assertEquals("http://192.168.1.5:38189", link?.serverUrl)
    }

    @Test
    fun `parse just hostname`() {
        val text = "mytabletpc"
        val link = ConnectLinkParser.parse(text)
        assertEquals("http://mytabletpc:38189", link?.serverUrl)
    }

    @Test
    fun `returns null for empty string`() {
        assertNull(ConnectLinkParser.parse(""))
        assertNull(ConnectLinkParser.parse("   "))
    }

    @Test
    fun `normalize URL adds default port for http`() {
        val link = ConnectLinkParser.parse("10.0.0.1")
        assertEquals("http://10.0.0.1:38189", link?.serverUrl)
    }

    @Test
    fun `preserves existing port in input`() {
        val link = ConnectLinkParser.parse("10.0.0.1:3000")
        assertEquals("http://10.0.0.1:3000", link?.serverUrl)
    }

    @Test
    fun `parse https URL`() {
        val link = ConnectLinkParser.parse("https://secure.example.com/api")
        assertEquals("https://secure.example.com/api", link?.serverUrl)
    }

    @Test
    fun `decode url encoded characters in query`() {
        val qr = "openchamber://connect?server=http%3A%2F%2F192.168.0.100%3A38189"
        val link = ConnectLinkParser.parse(qr)
        assertEquals("http://192.168.0.100:38189", link?.serverUrl)
    }
}
