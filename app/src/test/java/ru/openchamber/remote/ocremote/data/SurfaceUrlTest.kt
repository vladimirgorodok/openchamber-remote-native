package ru.openchamber.remote.ocremote.data

import org.junit.Test
import org.junit.Assert.*

/** Юнит-тесты для SurfaceUrl — чистая логика, без Android API. */
class SurfaceUrlTest {

    @Test
    fun `apply surface to mobile when desktop is false`() {
        val input = "http://192.168.1.5:38189/settings"
        val result = SurfaceUrl.apply(input, desktop = false)
        assertEquals("http://192.168.1.5:38189/settings?surface=mobile", result)
    }

    @Test
    fun `apply surface to desktop when desktop is true`() {
        val input = "http://192.168.1.5:38189/settings"
        val result = SurfaceUrl.apply(input, desktop = true)
        assertEquals("http://192.168.1.5:38189/settings?surface=desktop", result)
    }

    @Test
    fun `replace existing surface parameter`() {
        val input = "http://192.168.1.5:38189/chat?surface=mobile&tab=history"
        val result = SurfaceUrl.apply(input, desktop = true)
        assertEquals("http://192.168.1.5:38189/chat?tab=history&surface=desktop", result)
    }

    @Test
    fun `preserve query parameters and fragment`() {
        val input = "http://192.168.1.5:38189/session/abc?format=json#section"
        val result = SurfaceUrl.apply(input, desktop = false)
        assertEquals("http://192.168.1.5:38189/session/abc?format=json&surface=mobile#section", result)
    }

    @Test
    fun `return empty or blank URL unchanged`() {
        assertEquals("", SurfaceUrl.apply("", desktop = true))
        assertEquals("   ", SurfaceUrl.apply("   ", desktop = true))
    }

    @Test
    fun `no additional params with only surface`() {
        val input = "http://10.0.0.1:3000/"
        val result = SurfaceUrl.apply(input, desktop = true)
        assertEquals("http://10.0.0.1:3000/?surface=desktop", result)
    }
}
