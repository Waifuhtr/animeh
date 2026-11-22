package com.animeh.app.data

import com.animeh.app.data.remote.ResilientDns
import okhttp3.Dns
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.concurrent.atomic.AtomicInteger

private fun dns(body: (String) -> List<InetAddress>): Dns = object : Dns {
    override fun lookup(hostname: String): List<InetAddress> = body(hostname)
}

class ResilientDnsTest {

    private val v4 = InetAddress.getByName("192.0.2.1")
    private val v6 = InetAddress.getByName("2001:db8::1")
    private val other = InetAddress.getByName("198.51.100.7")

    @Test
    fun `ipv4 addresses come first`() {
        assertEquals(listOf(v4, v6), ResilientDns.preferIpv4(listOf(v6, v4)))
    }

    @Test
    fun `a slow system resolver loses to the fallback`() {
        val slow = dns { Thread.sleep(5_000); listOf(v4) }
        val fast = dns { listOf(other) }

        val started = System.currentTimeMillis()
        val answer = ResilientDns(slow, fast).lookup("example.com")
        val took = System.currentTimeMillis() - started

        assertEquals(listOf(other), answer)
        assertTrue("took $took ms", took < 3_000)
    }

    @Test
    fun `a failing system resolver falls back`() {
        val broken = dns { throw UnknownHostException(it) }
        val answer = ResilientDns(broken, dns { listOf(other) }).lookup("example.com")
        assertEquals(listOf(other), answer)
    }

    @Test
    fun `answers are kept`() {
        val asked = AtomicInteger()
        val resolver = ResilientDns(dns { asked.incrementAndGet(); listOf(v6, v4) }, null)

        assertEquals(listOf(v4, v6), resolver.lookup("example.com"))
        resolver.lookup("example.com")

        assertEquals(1, asked.get())
    }

    @Test(expected = UnknownHostException::class)
    fun `nothing known and nobody answers is an error`() {
        ResilientDns(dns { throw UnknownHostException(it) }, dns { throw UnknownHostException(it) })
            .lookup("example.com")
    }
}
