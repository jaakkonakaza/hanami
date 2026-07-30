package fi.aalto.cs.hanami.aplus

import fi.aalto.cs.hanami.outbound.ValidatingDns
import fi.aalto.cs.hanami.outbound.ValidatingOutboundResourceFetcher
import fi.aalto.cs.hanami.outbound.createOutboundHttpClient
import kotlinx.coroutines.runBlocking
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.charset.StandardCharsets
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

class OutboundResourcesTest {
    @Test
    fun `transport connects to the validated address without replacing the hostname`() =
        runBlocking {
            val loopback = InetAddress.getByName("127.0.0.1")
            ServerSocket(0, 1, loopback).use { server ->
                server.soTimeout = 5_000
                val requestLines = CompletableFuture<List<String>>()
                val serverThread =
                    thread {
                        runCatching {
                            server.accept().use { socket ->
                                socket.soTimeout = 5_000
                                val reader = socket.getInputStream().bufferedReader(StandardCharsets.US_ASCII)
                                val lines =
                                    buildList {
                                        while (true) {
                                            val line = reader.readLine()
                                            if (line.isNullOrEmpty()) break
                                            add(line)
                                        }
                                    }
                                requestLines.complete(lines)
                                socket.getOutputStream().write(
                                    "HTTP/1.1 200 OK\r\nContent-Length: 2\r\nConnection: close\r\n\r\nok"
                                        .toByteArray(StandardCharsets.US_ASCII),
                                )
                            }
                        }.onFailure(requestLines::completeExceptionally)
                    }
                val pinnedAddress = InetAddress.getByAddress("course-config.invalid", loopback.address)
                val dns =
                    ValidatingDns(
                        delegate =
                            { hostname ->
                                assertEquals("course-config.invalid", hostname)
                                listOf(pinnedAddress)
                            },
                        validate = { hostname, addresses ->
                            assertEquals("course-config.invalid", hostname)
                            assertSame(pinnedAddress, addresses.single())
                        },
                    )
                createOutboundHttpClient(dns = dns).use { client ->
                    val body =
                        ValidatingOutboundResourceFetcher(client = client).fetch(
                            "http://course-config.invalid:${server.localPort}/config.json",
                            maxBytes = 100,
                            timeoutMillis = 5_000,
                        )
                    assertEquals("ok", body.decodeToString())
                }

                val lines = requestLines.get(5, TimeUnit.SECONDS)
                serverThread.join(5_000)
                assertEquals("GET /config.json HTTP/1.1", lines.first())
                assertEquals(
                    "Host: course-config.invalid:${server.localPort}",
                    lines.first { it.startsWith("Host:", ignoreCase = true) },
                )
            }
        }
}
