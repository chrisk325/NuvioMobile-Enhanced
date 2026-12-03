package com.nuvio.app.features.usenet

import java.io.DataInputStream
import java.io.FileDescriptor
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.net.SocketAddress
import java.net.SocketException
import java.net.SocketImpl
import javax.net.SocketFactory
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import okhttp3.Authenticator
import okhttp3.Credentials
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.internal.tls.OkHostnameVerifier

/** The indexer proxy could not be used. Requests never fall back to a direct connection. */
internal class IndexerProxyException(message: String) : IOException(message)

/**
 * Sends every request of this client through [proxy]; with none, the client is unchanged.
 * Nothing here falls back to a direct connection: a proxy that cannot be reached fails the request.
 */
internal fun OkHttpClient.Builder.indexerProxy(
    proxy: IndexerProxy?,
    // Tests swap these for their own certificates; the app uses the platform's trust.
    proxyTls: SSLSocketFactory = SSLContext.getDefault().socketFactory,
    proxyHostnameVerifier: HostnameVerifier = OkHostnameVerifier,
): OkHttpClient.Builder {
    proxy ?: return this
    return when (proxy.type) {
        IndexerProxy.Type.HTTP, IndexerProxy.Type.HTTPS -> {
            proxy(Proxy(Proxy.Type.HTTP, InetSocketAddress.createUnresolved(proxy.host, proxy.port)))
            if (proxy.type == IndexerProxy.Type.HTTPS) {
                // OkHttp still speaks HTTP proxy (CONNECT, login) but over a TLS link to the proxy.
                // OkHttp pools connections by Dns, not by socket factory: a Dns of this client's own
                // keeps it from reusing a plain-text connection an http:// proxy at the same address opened.
                socketFactory(TlsProxySocketFactory(proxy, proxyTls, proxyHostnameVerifier)).dns(ProxyHostDns())
            }
            if (proxy.hasCredentials) proxyAuthenticator(basicProxyAuthenticator(proxy)) else this
        }
        // OkHttp's own SOCKS support goes through java.net, which reads credentials from the
        // process-wide Authenticator. A socket of our own keeps the login with this client.
        IndexerProxy.Type.SOCKS5 -> proxy(Proxy.NO_PROXY).dns(ProxyResolvedDns()).socketFactory(Socks5SocketFactory(proxy))
    }
}

private fun basicProxyAuthenticator(proxy: IndexerProxy) = Authenticator { _, response ->
    // Asked once, preemptively for CONNECT; a second 407 means the login was refused.
    if (response.request.header("Proxy-Authorization") != null) null
    else response.request.newBuilder()
        .header("Proxy-Authorization", Credentials.basic(proxy.username, proxy.password, Charsets.UTF_8))
        .build()
}

/**
 * Hands OkHttp an address that only carries the name, so the SOCKS proxy resolves it and the
 * device never looks the indexer up. 0.0.0.0 is never dialled: [Socks5Socket] sends the name.
 * One per client: OkHttp pools connections by Dns among other things, not by socket factory, so
 * a shared instance would let a client reuse connections another SOCKS proxy opened.
 */
internal class ProxyResolvedDns : Dns {
    override fun lookup(hostname: String): List<InetAddress> =
        listOf(InetAddress.getByAddress(hostname, byteArrayOf(0, 0, 0, 0)))
}

/** The system resolver, as a separate instance so that connections are pooled per client. */
private class ProxyHostDns : Dns {
    override fun lookup(hostname: String): List<InetAddress> = Dns.SYSTEM.lookup(hostname)
}

internal class TlsProxySocketFactory(
    private val proxy: IndexerProxy,
    private val tls: SSLSocketFactory,
    private val verifier: HostnameVerifier,
) : SocketFactory() {
    override fun createSocket(): Socket = TlsProxySocket(proxy, tls, verifier)
    override fun createSocket(host: String?, port: Int): Socket = unsupported()
    override fun createSocket(host: String?, port: Int, localHost: InetAddress?, localPort: Int): Socket = unsupported()
    override fun createSocket(host: InetAddress?, port: Int): Socket = unsupported()
    override fun createSocket(address: InetAddress?, port: Int, localAddress: InetAddress?, localPort: Int): Socket = unsupported()
    private fun unsupported(): Nothing = throw UnsupportedOperationException("Connect through connect()")
}

/**
 * A socket whose connect() opens TLS to an HTTPS proxy and checks the proxy's certificate against
 * its name before anything is sent. Everything OkHttp writes, the CONNECT and the login included,
 * then goes through that TLS link; a TLS connection to an https:// indexer runs inside it.
 *
 * It has no file descriptor of its own: a TLS socket layered on top must read and write through
 * these streams, never the TCP connection underneath, which carries the proxy's TLS.
 */
internal class TlsProxySocket(
    private val proxy: IndexerProxy,
    private val tls: SSLSocketFactory,
    private val verifier: HostnameVerifier,
) : Socket(NoDescriptorSocketImpl()) {
    @Volatile private var secure: SSLSocket? = null
    @Volatile private var closed = false
    private var timeout = 0
    private var noDelay = true

    override fun connect(endpoint: SocketAddress?) = connect(endpoint, 0)

    override fun connect(endpoint: SocketAddress?, timeout: Int) {
        val address = endpoint as? InetSocketAddress ?: throw IllegalArgumentException("Unsupported address")
        if (closed) throw SocketException("Socket is closed")
        if (secure != null) throw SocketException("Already connected")
        val raw = Socket()
        try {
            raw.tcpNoDelay = noDelay
            raw.connect(address, timeout)
        } catch (e: IOException) {
            raw.close()
            throw IndexerProxyException("Could not reach the HTTPS proxy")
        }
        val socket = try {
            // The proxy's name, not the address dialled: it is what SNI sends and what the certificate must name.
            tls.createSocket(raw, proxy.host, proxy.port, true) as SSLSocket
        } catch (e: IOException) {
            raw.close()
            throw IndexerProxyException("Could not start TLS with the HTTPS proxy")
        }
        try {
            // The handshake is bounded like the connection it stands in for.
            socket.soTimeout = if (timeout > 0) timeout else HANDSHAKE_TIMEOUT_MS
            socket.startHandshake()
            if (!verifier.verify(proxy.host, socket.session)) {
                throw IndexerProxyException("The HTTPS proxy's certificate is not valid for its name")
            }
            socket.soTimeout = this.timeout
        } catch (e: IOException) {
            socket.close()
            throw e as? IndexerProxyException ?: IndexerProxyException("The HTTPS proxy's TLS could not be verified")
        }
        if (closed) {
            socket.close()
            throw SocketException("Socket is closed")
        }
        secure = socket
    }

    private fun connected(): SSLSocket = secure ?: throw SocketException(if (closed) "Socket is closed" else "Socket is not connected")

    override fun getInputStream(): InputStream = connected().inputStream
    override fun getOutputStream(): OutputStream = connected().outputStream

    override fun close() {
        closed = true
        secure?.close()
    }

    override fun isClosed(): Boolean = closed || secure?.isClosed == true
    override fun isConnected(): Boolean = secure?.isConnected == true
    override fun isBound(): Boolean = secure?.isBound == true
    override fun isInputShutdown(): Boolean = secure?.isInputShutdown == true
    override fun isOutputShutdown(): Boolean = secure?.isOutputShutdown == true
    // TLS cannot half-close; closing is the only way to end it.
    override fun shutdownInput() = connected().shutdownInput()
    override fun shutdownOutput() = connected().shutdownOutput()

    override fun setSoTimeout(timeout: Int) {
        require(timeout >= 0) { "timeout < 0" }
        this.timeout = timeout
        secure?.soTimeout = timeout
    }
    override fun getSoTimeout(): Int = timeout
    override fun setTcpNoDelay(on: Boolean) {
        noDelay = on
        secure?.tcpNoDelay = on
    }
    override fun getTcpNoDelay(): Boolean = noDelay
    override fun setKeepAlive(on: Boolean) { secure?.keepAlive = on }
    override fun getKeepAlive(): Boolean = secure?.keepAlive == true

    override fun getInetAddress(): InetAddress? = secure?.inetAddress
    override fun getPort(): Int = secure?.port ?: 0
    override fun getLocalAddress(): InetAddress = secure?.localAddress ?: InetAddress.getByAddress(byteArrayOf(0, 0, 0, 0))
    override fun getLocalPort(): Int = secure?.localPort ?: -1
    override fun getRemoteSocketAddress(): SocketAddress? = secure?.remoteSocketAddress
    override fun getLocalSocketAddress(): SocketAddress? = secure?.localSocketAddress
    override fun toString(): String = "TlsProxySocket[${proxy.displayName()}]"

    private companion object {
        const val HANDSHAKE_TIMEOUT_MS = 15_000
    }
}

/**
 * The impl of a socket that only forwards to another. Its descriptor cannot be read, so a TLS
 * socket layered over a [TlsProxySocket] (Conscrypt checks for one) uses the streams instead.
 */
private class NoDescriptorSocketImpl : SocketImpl() {
    override fun getFileDescriptor(): FileDescriptor = throw UnsupportedOperationException("No file descriptor")
    override fun create(stream: Boolean) = unsupported()
    override fun connect(host: String?, port: Int) = unsupported()
    override fun connect(address: InetAddress?, port: Int) = unsupported()
    override fun connect(address: SocketAddress?, timeout: Int) = unsupported()
    override fun bind(host: InetAddress?, port: Int) = unsupported()
    override fun listen(backlog: Int) = unsupported()
    override fun accept(s: SocketImpl?) = unsupported()
    override fun getInputStream(): InputStream = unsupported()
    override fun getOutputStream(): OutputStream = unsupported()
    override fun available(): Int = unsupported()
    override fun close() = Unit
    override fun sendUrgentData(data: Int) = unsupported()
    override fun setOption(optID: Int, value: Any?) = Unit
    override fun getOption(optID: Int): Any? = null
    private fun unsupported(): Nothing = throw SocketException("Not supported")
}

internal class Socks5SocketFactory(private val proxy: IndexerProxy) : SocketFactory() {
    override fun createSocket(): Socket = Socks5Socket(proxy)
    override fun createSocket(host: String?, port: Int): Socket = unsupported()
    override fun createSocket(host: String?, port: Int, localHost: InetAddress?, localPort: Int): Socket = unsupported()
    override fun createSocket(host: InetAddress?, port: Int): Socket = unsupported()
    override fun createSocket(address: InetAddress?, port: Int, localAddress: InetAddress?, localPort: Int): Socket = unsupported()
    private fun unsupported(): Nothing = throw UnsupportedOperationException("Connect through connect()")
}

/** A socket whose connect() reaches the target through a SOCKS5 proxy (RFC 1928, RFC 1929 login). */
internal class Socks5Socket(private val proxy: IndexerProxy) : Socket() {
    override fun connect(endpoint: SocketAddress?, timeout: Int) {
        val target = endpoint as? InetSocketAddress ?: throw IllegalArgumentException("Unsupported address")
        try {
            super.connect(InetSocketAddress(proxy.host, proxy.port), timeout)
        } catch (e: IOException) {
            throw IndexerProxyException("Could not reach the SOCKS proxy")
        }
        val previous = soTimeout
        // The handshake is bounded like the connection it stands in for.
        soTimeout = if (timeout > 0) timeout else HANDSHAKE_TIMEOUT_MS
        try {
            handshake(target)
        } catch (e: IOException) {
            close()
            throw e as? IndexerProxyException ?: IndexerProxyException("The SOCKS proxy did not answer")
        }
        soTimeout = previous
    }

    private fun handshake(target: InetSocketAddress) {
        val output = getOutputStream()
        val input = DataInputStream(getInputStream())
        val login = proxy.hasCredentials
        output.write(if (login) byteArrayOf(5, 2, 0, 2) else byteArrayOf(5, 1, 0))
        output.flush()
        if (input.readUnsignedByte() != 5) throw IndexerProxyException("Not a SOCKS5 proxy")
        when (input.readUnsignedByte()) {
            0 -> Unit
            2 -> {
                if (!login) throw IndexerProxyException("The SOCKS proxy requires a login")
                val user = proxy.username.toByteArray(Charsets.UTF_8)
                val password = proxy.password.toByteArray(Charsets.UTF_8)
                output.write(byteArrayOf(1, user.size.toByte()) + user + byteArrayOf(password.size.toByte()) + password)
                output.flush()
                input.readUnsignedByte()
                if (input.readUnsignedByte() != 0) throw IndexerProxyException("The SOCKS proxy refused the login")
            }
            else -> throw IndexerProxyException("The SOCKS proxy offers no usable login method")
        }
        val port = byteArrayOf((target.port shr 8).toByte(), target.port.toByte())
        // The name OkHttp asked for, never a reverse lookup of an address.
        val host = target.hostString
        // OkHttp skips DNS for an address literal; anything else came from ProxyResolvedDns.
        val literal = target.address?.takeIf { isLiteral(host) }
        val destination = when (literal) {
            is Inet4Address -> byteArrayOf(1) + literal.address
            is Inet6Address -> byteArrayOf(4) + literal.address
            else -> {
                val name = host.toByteArray(Charsets.US_ASCII)
                if (name.isEmpty() || name.size > 255) throw IndexerProxyException("Invalid target name")
                byteArrayOf(3, name.size.toByte()) + name
            }
        }
        output.write(byteArrayOf(5, 1, 0) + destination + port)
        output.flush()
        if (input.readUnsignedByte() != 5) throw IndexerProxyException("Not a SOCKS5 proxy")
        val reply = input.readUnsignedByte()
        if (reply != 0) throw IndexerProxyException("The SOCKS proxy refused the connection ($reply)")
        input.readUnsignedByte()
        val bound = when (input.readUnsignedByte()) {
            1 -> 4
            4 -> 16
            3 -> input.readUnsignedByte()
            else -> throw IndexerProxyException("Invalid SOCKS reply")
        }
        input.readFully(ByteArray(bound + 2))
    }

    private fun isLiteral(host: String) = host.isNotEmpty() && (host.all { it.isDigit() || it == '.' } || ':' in host)

    private companion object {
        const val HANDSHAKE_TIMEOUT_MS = 15_000
    }
}
