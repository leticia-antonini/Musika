package dev.musika.data.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ServerUrlTest {
    private fun n(s: String) = ServerUrl.normalize(s)?.toString()

    @Test fun addsSchemeAndKeepsPort() {
        assertEquals("http://192.168.0.10:4533/", n(" 192.168.0.10:4533 "))
        assertEquals("https://musika.casa/", n("https://musika.casa/"))
        assertEquals("http://h:4533/", n("h:4533/api/v1"))
    }

    @Test fun keepsSubpath() {
        val url = ServerUrl.normalize("https://casa.net/musika")!!
        assertEquals("https://casa.net/musika/api/v1/", ServerUrl.apiBase(url).toString())
        assertEquals("https://casa.net/musika/api/v1/covers/abc.jpg", ServerUrl.cover(url, "abc.jpg"))
    }

    @Test fun apiBaseAtRoot() {
        assertEquals("http://h:4533/api/v1/", ServerUrl.apiBase(ServerUrl.normalize("h:4533")!!).toString())
        assertEquals("http://h:4533/api/v1/tracks/7/stream", ServerUrl.stream(ServerUrl.normalize("h:4533")!!, 7))
    }

    @Test fun rejectsGarbage() {
        assertNull(n(""))
        assertNull(n("ftp://x"))
        assertNull(n("não é endereço"))
    }
}
