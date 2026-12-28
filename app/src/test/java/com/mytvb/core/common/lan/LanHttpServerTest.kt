package com.mytvb.core.common.lan

import com.mytvb.feature.marmot.web.isCurrentPageError
import com.mytvb.feature.player.sponsor.SponsorConfigServer
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream

class LanHttpServerTest {
    private fun receive(headers: String, body: String = "", target: String = "/api/config?t=abc") =
        LanRequest.read(ByteArrayInputStream(("POST $target HTTP/1.1\r\n$headers\r\n\r\n$body")
            .toByteArray()), "abc", "/api/config")

    @Test fun reopeningDialogRevokesOldTokenAndCannotCommitFromAClosedSession() {
        val loopback = java.net.InetAddress.getLoopbackAddress()
        val received = java.util.concurrent.ArrayBlockingQueue<java.net.Socket>(1)
        val server = LanHttpServer(bindAddress = loopback) { socket, _ ->
            received.offer(socket)
            socket.getOutputStream().write("ok".toByteArray())
        }
        fun get(token: String) = java.net.Socket(loopback, requireNotNull(server.port)).use { socket ->
            socket.soTimeout = 3000
            socket.getOutputStream().write("GET /api/test?t=$token HTTP/1.1\r\n\r\n".toByteArray())
            socket.getInputStream().bufferedReader().readLine()
        }
        try {
            assertTrue(server.start())
            val first = server.token
            assertTrue(first.matches(Regex("[0-9a-f]{32}")))
            assertEquals("ok", get(first))
            server.stop()
            assertTrue(server.start())
            assertNotEquals(first, server.token)
            server.ifActive(received.remove()) { fail("committed after stop") }
            assertTrue(get(first).startsWith("HTTP/1.1 403"))
            assertEquals("ok", get(server.token))
        } finally {
            server.stop()
        }
        assertNull(server.port)
        assertTrue(server.token.isEmpty())
    }

    @Test fun rejectsUnauthenticatedBeforeReadingHeadersOrBody() {
        val data = "POST /api/config?t=wrong HTTP/1.1\r\nContent-Length: 9\r\n\r\n".byteInputStream()
        assertEquals(403, assertThrows(LanRequest.Invalid::class.java) {
            LanRequest.read(data, "abc", "/api/config")
        }.status)
        assertEquals('C'.code, data.read())
    }

    @Test fun rejectsUnsupportedLengthsAndTruncatedBodies() {
        for (header in listOf("Host: test", "Content-Length: -1", "Content-Length: 2147483648",
            "Content-Length: 1\r\nContent-Length: 1", "Content-Length: 1\r\nTransfer-Encoding: chunked",
            "Content-Length: 2", "Content-Length: 16385", "X: " + "a".repeat(8192))) {
            assertThrows(LanRequest.Invalid::class.java) { receive(header, "x") }
        }
        assertEquals(16384, receive("Content-Length: 16384", "x".repeat(16384)).body.length)
        assertThrows(LanRequest.Invalid::class.java) { receive("Content-Length: 1", "x", "/".repeat(2049)) }
    }

    @Test fun utf8BodyIsMeasuredInBytesAndOnlyExplicitEmptyClears() {
        val body = """{"url":"https://example.com/中文"}"""
        assertEquals(body, receive("Content-Length: " + body.toByteArray().size, body).body)
        assertNotNull(SponsorConfigServer.parseAddress(body))
        assertEquals("", SponsorConfigServer.parseAddress("""{"url":""}"""))
        for (invalid in listOf("{}", "null", """{"url":1}""", """{"url":"file:///a"}""",
            """{"url":" "}""", """{"url":"https://example.com","url":""}""", """{"url":""}{}"""))
            assertNull(SponsorConfigServer.parseAddress(invalid))
    }

    @Test fun logsAllowGetButDoNotAcceptConfigPosts() {
        val get = "GET /api/files/download?t=abc&name=test%20file HTTP/1.1\r\n\r\n"
        assertEquals("test file", LanRequest.read(get.byteInputStream(), "abc", null).query["name"])
        assertThrows(LanRequest.Invalid::class.java) { LanRequest.read(get.byteInputStream(), "other", null) }
        assertThrows(LanRequest.Invalid::class.java) {
            LanRequest.read("POST /api/config?t=abc HTTP/1.1\r\n".byteInputStream(), "abc", null)
        }
    }

    @Test fun subresourcesAndPreviousChannelNeverSwitchCurrentChannel() {
        val url = "https://example.com/live"
        assertTrue(isCurrentPageError("$url#player", url, url))
        assertFalse(isCurrentPageError(url, url, "$url/script.js"))
        assertFalse(isCurrentPageError("$url/next", url, url))
        assertFalse(isCurrentPageError(null, null, null))
    }
}
