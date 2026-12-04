@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nuvio.app.features.usenet

import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.pointed
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.io.IOException
import platform.Foundation.NSData
import platform.Foundation.NSError
import platform.Foundation.NSURLErrorDomain
import platform.Foundation.NSURLSession
import platform.Foundation.NSURLSessionConfiguration
import platform.Foundation.NSURLSessionStreamTask
import platform.Foundation.create
import platform.posix.AF_INET
import platform.posix.AF_INET6
import platform.posix.AF_UNSPEC
import platform.posix.SOCK_STREAM
import platform.posix.addrinfo
import platform.posix.freeaddrinfo
import platform.posix.getaddrinfo
import platform.posix.memcpy
import platform.posix.memset
import platform.posix.sockaddr_in
import platform.posix.sockaddr_in6

/**
 * NNTP connections for the provider test and tuner over URLSession stream tasks: TLS with the
 * system's trust roots and the host name checked, as the engine dials. Never through a proxy.
 */
internal object UrlSessionNntpDialer : NntpDialer {
    private val session: NSURLSession by lazy {
        val configuration = NSURLSessionConfiguration.ephemeralSessionConfiguration
        // The engine dials providers directly; a test through a system proxy would not show that.
        configuration.connectionProxyDictionary = emptyMap<Any?, Any?>()
        NSURLSession.sessionWithConfiguration(configuration)
    }

    override suspend fun resolve(host: String): List<NntpAddress> = withContext(Dispatchers.IO) {
        memScoped {
            val hints = alloc<addrinfo>()
            memset(hints.ptr, 0, sizeOf<addrinfo>().convert())
            hints.ai_family = AF_UNSPEC
            hints.ai_socktype = SOCK_STREAM
            val result = alloc<CPointerVar<addrinfo>>()
            if (getaddrinfo(host, null, hints.ptr, result.ptr) != 0) throw IOException("Unknown host")
            val addresses = mutableListOf<NntpAddress>()
            try {
                var entry = result.value
                while (entry != null) {
                    val info = entry.pointed
                    val socket = info.ai_addr
                    if (socket != null) when (info.ai_family) {
                        AF_INET -> addresses += NntpAddress(bytes(socket.reinterpret<sockaddr_in>().pointed.sin_addr.ptr.reinterpret(), 4))
                        AF_INET6 -> addresses += ipv6(bytes(socket.reinterpret<sockaddr_in6>().pointed.sin6_addr.ptr.reinterpret(), 16))
                    }
                    entry = info.ai_next
                }
            } finally {
                freeaddrinfo(result.value)
            }
            addresses.distinctBy { it.bytes.toList() }.ifEmpty { throw IOException("Unknown host") }
        }
    }

    private fun bytes(source: CPointer<ByteVar>, count: Int) = ByteArray(count) { source[it] }

    /** An IPv4-mapped address as IPv4, as java.net.InetAddress returns it. */
    private fun ipv6(bytes: ByteArray): NntpAddress {
        val mapped = (0 until 10).all { bytes[it] == 0.toByte() } && bytes[10] == 0xFF.toByte() && bytes[11] == 0xFF.toByte()
        return NntpAddress(if (mapped) bytes.copyOfRange(12, 16) else bytes)
    }

    override suspend fun connect(host: String, port: Int, tls: Boolean): NntpStream {
        val task = session.streamTaskWithHostName(host, port.convert())
        // Queued ahead of every read and write: a failed handshake fails the first of them.
        if (tls) task.startSecureConnection()
        task.resume()
        return StreamTaskNntpStream(task)
    }
}

/**
 * One stream task. A read or write that is cancelled closes the connection: what it would have
 * read can no longer be told apart from the next reply.
 */
private class StreamTaskNntpStream(private val task: NSURLSessionStreamTask) : NntpStream {
    override var timeoutMs: Int = SuspendNntpProviderTester.TIMEOUT_MS

    private val timeoutSeconds: Double get() = timeoutMs.coerceAtLeast(1) / 1000.0

    override suspend fun read(buffer: ByteArray): Int {
        if (buffer.isEmpty()) return 0
        return suspendCancellableCoroutine { continuation ->
            closeOnCancel(continuation)
            task.readDataOfMinLength(1uL, buffer.size.convert(), timeoutSeconds) { data, atEOF, error ->
                if (!continuation.isActive) return@readDataOfMinLength
                val size = data?.length?.toInt() ?: 0
                when {
                    error != null -> continuation.resumeWithException(failure(error))
                    size > 0 -> {
                        val count = minOf(size, buffer.size)
                        buffer.usePinned { memcpy(it.addressOf(0), data!!.bytes, count.convert()) }
                        continuation.resume(count)
                    }
                    atEOF -> continuation.resume(-1)
                    else -> continuation.resumeWithException(IOException("Connection closed"))
                }
            }
        }
    }

    override suspend fun write(bytes: ByteArray) {
        if (bytes.isEmpty()) return
        val data = bytes.usePinned { NSData.create(bytes = it.addressOf(0), length = bytes.size.convert()) }
        suspendCancellableCoroutine { continuation ->
            closeOnCancel(continuation)
            task.writeData(data, timeoutSeconds) { error ->
                if (!continuation.isActive) return@writeData
                if (error != null) continuation.resumeWithException(failure(error)) else continuation.resume(Unit)
            }
        }
    }

    override fun close() {
        task.cancel()
    }

    private fun closeOnCancel(continuation: CancellableContinuation<*>) {
        continuation.invokeOnCancellation { task.cancel() }
    }

    /** TLS failures apart from the rest, which mean the server could not be reached or left. */
    private fun failure(error: NSError): IOException {
        val code = error.code
        val tls = (error.domain == NSURLErrorDomain && code in -1206L..-1200L) || code in -9899L..-9800L
        return if (tls) NntpTlsException() else IOException("Connection failed")
    }
}
