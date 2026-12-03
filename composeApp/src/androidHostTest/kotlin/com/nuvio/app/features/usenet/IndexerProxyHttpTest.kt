package com.nuvio.app.features.usenet

import java.io.DataInputStream
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Base64
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class IndexerProxyHttpTest {
    private fun client(proxy: IndexerProxy?) = OkHttpClient.Builder().connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS).indexerProxy(proxy).build()

    private fun OkHttpClient.get(url: String) = newCall(Request.Builder().url(url).build()).execute().use { it.code to it.body!!.string() }

    @Test fun `an http proxy receives the request and answers a challenge with the login`() {
        MockWebServer().use { proxy ->
            proxy.enqueue(MockResponse().setResponseCode(407).addHeader("Proxy-Authenticate", "Basic realm=\"p\""))
            proxy.enqueue(MockResponse().setBody("caps"))
            val via = IndexerProxy(IndexerProxy.Type.HTTP, proxy.hostName, proxy.port, "me", "pä ss")
            assertEquals(200 to "caps", client(via).get("http://indexer.example/api?t=caps"))
            val first = proxy.takeRequest()
            assertEquals("indexer.example", first.requestUrl!!.host)
            assertNull(first.getHeader("Proxy-Authorization"))
            val second = proxy.takeRequest()
            assertEquals("Basic " + Base64.getEncoder().encodeToString("me:pä ss".toByteArray()), second.getHeader("Proxy-Authorization"))
        }
    }

    @Test fun `a refused proxy login is not retried`() {
        MockWebServer().use { proxy ->
            repeat(3) { proxy.enqueue(MockResponse().setResponseCode(407)) }
            val via = IndexerProxy(IndexerProxy.Type.HTTP, proxy.hostName, proxy.port, "me", "wrong")
            assertEquals(407, client(via).get("http://indexer.example/api").first)
            assertEquals(2, proxy.requestCount)
        }
    }

    @Test fun `an unreachable proxy fails without a direct request`() {
        MockWebServer().use { indexer ->
            indexer.enqueue(MockResponse().setBody("direct"))
            val closed = ServerSocket(0).use { it.localPort }
            for (type in IndexerProxy.Type.entries) {
                try {
                    client(IndexerProxy(type, "127.0.0.1", closed)).get(indexer.url("/api").toString())
                    fail("$type reached the indexer")
                } catch (_: IOException) {
                }
            }
            assertEquals(0, indexer.requestCount)
        }
    }

    @Test fun `an https proxy is reached over tls and gets the login there`() {
        MockWebServer().use { proxy ->
            proxy.useHttps(serverTls(proxyCert).sslSocketFactory(), false)
            proxy.enqueue(MockResponse().setResponseCode(407).addHeader("Proxy-Authenticate", "Basic realm=\"p\""))
            proxy.enqueue(MockResponse().setBody("caps"))
            val via = IndexerProxy(IndexerProxy.Type.HTTPS, "localhost", proxy.port, "me", "pw")
            assertEquals(200 to "caps", tlsClient(via, trust(proxyCert)).get("http://indexer.example/api?t=caps"))
            val first = proxy.takeRequest()
            assertEquals("indexer.example", first.requestUrl!!.host)
            assertNotNull(first.handshake)
            val second = proxy.takeRequest()
            assertNotNull(second.handshake)
            assertEquals("Basic " + Base64.getEncoder().encodeToString("me:pw".toByteArray()), second.getHeader("Proxy-Authorization"))
        }
    }

    @Test fun `an https indexer is reached through a tunnel inside the https proxy's tls`() {
        MockWebServer().use { indexer ->
            indexer.useHttps(serverTls(indexerCert).sslSocketFactory(), false)
            indexer.enqueue(MockResponse().setBody("caps"))
            FakeTlsProxy(serverTls(proxyCert), indexer.port).use { proxy ->
                val via = IndexerProxy(IndexerProxy.Type.HTTPS, "localhost", proxy.port, "me", "pw")
                val client = tlsClient(via, trust(proxyCert)).newBuilder()
                    .sslSocketFactory(trust(indexerCert).sslSocketFactory(), trust(indexerCert).trustManager).build()
                // .invalid never resolves: only the proxy may handle it.
                assertEquals(200 to "caps", client.get("https://indexer.invalid/api?t=caps"))
                assertEquals("CONNECT indexer.invalid:443 HTTP/1.1", proxy.requests.first().first())
                val login = proxy.requests.last().firstOrNull { it.startsWith("Proxy-Authorization:", ignoreCase = true) }
                assertEquals("Proxy-Authorization: Basic " + Base64.getEncoder().encodeToString("me:pw".toByteArray()), login)
                val reached = indexer.takeRequest()
                assertEquals("/api?t=caps", reached.path)
                assertNotNull(reached.handshake)
            }
        }
    }

    @Test fun `an https proxy whose certificate names another host gets nothing`() {
        val other = HeldCertificate.Builder().addSubjectAlternativeName("other.example").build()
        MockWebServer().use { proxy ->
            proxy.useHttps(serverTls(other).sslSocketFactory(), false)
            proxy.enqueue(MockResponse().setBody("caps"))
            try {
                tlsClient(IndexerProxy(IndexerProxy.Type.HTTPS, "localhost", proxy.port, "me", "pw"), trust(other))
                    .get("http://indexer.example/api")
                fail("certificate accepted")
            } catch (e: IOException) {
                assertTrue(e.toString(), e is IndexerProxyException)
            }
            assertEquals(0, proxy.requestCount)
        }
    }

    @Test fun `an https proxy with an untrusted certificate gets nothing`() {
        MockWebServer().use { proxy ->
            proxy.useHttps(serverTls(proxyCert).sslSocketFactory(), false)
            proxy.enqueue(MockResponse().setBody("caps"))
            try {
                tlsClient(IndexerProxy(IndexerProxy.Type.HTTPS, "localhost", proxy.port), trust(indexerCert)).get("http://indexer.example/api")
                fail("certificate accepted")
            } catch (e: IOException) {
                assertTrue(e.toString(), e is IndexerProxyException)
            }
            assertEquals(0, proxy.requestCount)
        }
    }

    @Test fun `clients for http and https proxies at one address never share connections`() {
        val a = OkHttpClient().newBuilder().indexerProxy(IndexerProxy(IndexerProxy.Type.HTTP, "p.example", 1)).build()
        val b = a.newBuilder().indexerProxy(IndexerProxy(IndexerProxy.Type.HTTPS, "p.example", 1)).build()
        assertTrue(a.dns !== b.dns)
    }

    @Test fun `socks5 sends the indexer's name, with the login, and never resolves it`() {
        MockWebServer().use { indexer ->
            indexer.enqueue(MockResponse().setBody("caps"))
            FakeSocks(indexer.port, login = "me" to "pw").use { socks ->
                val via = IndexerProxy(IndexerProxy.Type.SOCKS5, "127.0.0.1", socks.port, "me", "pw")
                // .invalid never resolves: only the proxy may handle it.
                assertEquals(200 to "caps", client(via).get("http://indexer.invalid:8080/api?t=caps"))
                assertEquals("indexer.invalid:8080", socks.asked)
            }
        }
    }

    @Test fun `socks5 refuses a login the proxy rejects`() {
        MockWebServer().use { indexer ->
            FakeSocks(indexer.port, login = "me" to "pw").use { socks ->
                try {
                    client(IndexerProxy(IndexerProxy.Type.SOCKS5, "127.0.0.1", socks.port, "me", "nope")).get("http://indexer.invalid/api")
                    fail("login accepted")
                } catch (e: IOException) {
                    assertTrue(e.toString(), e is IndexerProxyException)
                }
            }
            assertEquals(0, indexer.requestCount)
        }
    }

    @Test fun `socks5 connects to an address literal by address`() {
        MockWebServer().use { indexer ->
            indexer.enqueue(MockResponse().setBody("ok"))
            FakeSocks(indexer.port).use { socks ->
                assertEquals(200 to "ok", client(IndexerProxy(IndexerProxy.Type.SOCKS5, "127.0.0.1", socks.port)).get("http://10.1.2.3:81/"))
                assertEquals("10.1.2.3:81", socks.asked)
            }
        }
    }

    @Test fun `clients for different socks proxies never share connections`() {
        val a = OkHttpClient().newBuilder().indexerProxy(IndexerProxy(IndexerProxy.Type.SOCKS5, "a.example", 1)).build()
        val b = a.newBuilder().indexerProxy(IndexerProxy(IndexerProxy.Type.SOCKS5, "b.example", 1)).build()
        assertTrue(a.dns !== b.dns)
    }

    private val proxyCert = HeldCertificate.Builder().addSubjectAlternativeName("localhost").build()
    private val indexerCert = HeldCertificate.Builder().addSubjectAlternativeName("indexer.invalid").build()

    private fun serverTls(certificate: HeldCertificate) = HandshakeCertificates.Builder().heldCertificate(certificate).build()
    private fun trust(certificate: HeldCertificate) = HandshakeCertificates.Builder().addTrustedCertificate(certificate.certificate).build()

    private fun tlsClient(proxy: IndexerProxy, trust: HandshakeCertificates) = OkHttpClient.Builder().connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS).indexerProxy(proxy, trust.sslSocketFactory()).build()

    /**
     * An HTTPS proxy that answers CONNECT by tunnelling to localhost:[targetPort] and remembers each
     * request's head. It asks for a login once, as a proxy that requires one does.
     */
    private class FakeTlsProxy(tls: HandshakeCertificates, private val targetPort: Int) : AutoCloseable {
        private val server = tls.sslContext().serverSocketFactory.createServerSocket(0, 50, InetAddress.getLoopbackAddress())
        val port: Int get() = server.localPort
        val requests = java.util.concurrent.CopyOnWriteArrayList<List<String>>()

        init {
            thread(isDaemon = true) {
                while (!server.isClosed) {
                    val client = try { server.accept() } catch (_: IOException) { break }
                    thread(isDaemon = true) { runCatching { client.use(::serve) } }
                }
            }
        }

        private fun serve(client: Socket) {
            val input = client.getInputStream()
            val output = client.getOutputStream()
            while (true) {
                val head = generateSequence { readLine(input).takeIf { it.isNotEmpty() } }.toList()
                if (head.isEmpty()) return
                requests += head
                if (head.none { it.startsWith("Proxy-Authorization:", ignoreCase = true) }) {
                    output.write("HTTP/1.1 407 Login\r\nProxy-Authenticate: Basic realm=\"p\"\r\nContent-Length: 0\r\n\r\n".toByteArray())
                    output.flush()
                    continue
                }
                Socket(InetAddress.getLoopbackAddress(), targetPort).use { upstream ->
                    output.write("HTTP/1.1 200 Connection established\r\n\r\n".toByteArray())
                    output.flush()
                    val pump = thread(isDaemon = true) { runCatching { input.copyTo(upstream.getOutputStream()) } }
                    runCatching { upstream.getInputStream().copyTo(output) }
                    pump.interrupt()
                }
                return
            }
        }

        private fun readLine(input: java.io.InputStream): String {
            val line = StringBuilder()
            while (true) {
                val c = input.read()
                if (c < 0 || c == '\n'.code) return line.toString().trimEnd('\r')
                line.append(c.toChar())
            }
        }

        override fun close() = server.close()
    }

    /** A SOCKS5 server that connects every request to localhost:[targetPort] and remembers what was asked for. */
    private class FakeSocks(private val targetPort: Int, private val login: Pair<String, String>? = null) : AutoCloseable {
        private val server = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
        val port: Int get() = server.localPort
        @Volatile var asked: String? = null

        init {
            thread(isDaemon = true) {
                while (!server.isClosed) {
                    val client = try { server.accept() } catch (_: IOException) { break }
                    thread(isDaemon = true) { runCatching { client.use(::serve) } }
                }
            }
        }

        private fun serve(client: Socket) {
            val input = DataInputStream(client.getInputStream())
            val output = client.getOutputStream()
            check(input.readUnsignedByte() == 5)
            val methods = ByteArray(input.readUnsignedByte()).also(input::readFully)
            if (login != null) {
                check(2.toByte() in methods)
                output.write(byteArrayOf(5, 2))
                check(input.readUnsignedByte() == 1)
                val user = String(ByteArray(input.readUnsignedByte()).also(input::readFully))
                val password = String(ByteArray(input.readUnsignedByte()).also(input::readFully))
                val ok = user == login.first && password == login.second
                output.write(byteArrayOf(1, if (ok) 0 else 1))
                if (!ok) return
            } else {
                output.write(byteArrayOf(5, 0))
            }
            check(input.readUnsignedByte() == 5 && input.readUnsignedByte() == 1)
            input.readUnsignedByte()
            val host = when (input.readUnsignedByte()) {
                1 -> ByteArray(4).also(input::readFully).joinToString(".") { (it.toInt() and 0xff).toString() }
                3 -> String(ByteArray(input.readUnsignedByte()).also(input::readFully))
                else -> error("unexpected address type")
            }
            asked = "$host:${input.readUnsignedShort()}"
            Socket(InetAddress.getLoopbackAddress(), targetPort).use { upstream ->
                output.write(byteArrayOf(5, 0, 0, 1, 127, 0, 0, 1, 0, 0))
                val pump = thread(isDaemon = true) { runCatching { client.getInputStream().copyTo(upstream.getOutputStream()) } }
                runCatching { upstream.getInputStream().copyTo(output) }
                pump.interrupt()
            }
        }

        override fun close() = server.close()
    }
}
