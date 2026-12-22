package com.yehorsk.medicalplatformbackend.common.infra.antivirus

import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

class ClamAvClientTest {

    private val loopback = InetAddress.getByName("127.0.0.1")

    private fun scan(port: Int) = ClamAvClient(
        ClamAvProperties(host = "127.0.0.1", port = port, connectTimeoutMs = 2_000, readTimeoutMs = 2_000)
    ).scan("file".byteInputStream())

    /** A fake clamd that reads one small INSTREAM request and answers with [reply]. */
    private fun scanWithReply(reply: String): ScanResult = ServerSocket(0, 1, loopback).use { server ->
        thread(isDaemon = true) {
            server.accept().use { socket ->
                // command (10) + chunk length (4) + "file" (4) + terminating zero length (4)
                socket.getInputStream().readNBytes(22)
                socket.getOutputStream().write(reply.toByteArray())
            }
        }
        scan(server.localPort)
    }

    @Test
    fun `refused connection means ClamAV is unavailable`() {
        val freePort = ServerSocket(0, 1, loopback).use { it.localPort }

        assertFailsWith<ClamAvUnavailableException> { scan(freePort) }
    }

    @Test
    fun `connection closed without a reply means ClamAV is unavailable`() {
        assertFailsWith<ClamAvUnavailableException> { scanWithReply("") }
    }

    @Test
    fun `error reply is not treated as unavailable`() {
        val error = assertFailsWith<ClamAvException> { scanWithReply("stream: scan ERROR\u0000") }

        assertFalse(error is ClamAvUnavailableException)
    }

    @Test
    fun `clean reply is parsed`() {
        assertEquals(ScanResult.Clean, scanWithReply("stream: OK\u0000"))
    }
}
