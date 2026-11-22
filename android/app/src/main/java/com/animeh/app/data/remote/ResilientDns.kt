package com.animeh.app.data.remote

import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.dnsoverhttps.DnsOverHttps
import java.net.Inet4Address
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorCompletionService
import java.util.concurrent.Executors
import java.util.concurrent.ThreadFactory
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Name resolution that does not let one provider's network make the app slow.
 *
 * The same phone, the same app, the same 500 Mbps line speed: on one home
 * connection everything opened at once, on another the app took ages to start
 * and every screen crawled. The difference was the provider, and there are
 * three things a provider does that OkHttp 4 is defenceless against:
 *
 * **1. A resolver that is slow or silent.** OkHttp asks the system resolver
 * and waits. A provider's DNS that answers in three seconds — or drops the
 * first packet and answers on the retry five seconds later — puts that delay
 * in front of every new host: the API, the bucket, each image CDN. So the
 * system resolver gets [SYSTEM_HEAD_START_MS]; if it has not answered by then,
 * a DNS-over-HTTPS lookup to a public resolver runs beside it and whichever
 * answers first wins.
 *
 * **2. IPv6 that is handed out and does not work.** When the phone has an
 * IPv6 address, the system lists a host's IPv6 addresses first, and OkHttp 4
 * tries them strictly in order — it has no "happy eyeballs". A path where
 * IPv6 connects slowly, or connects and then stalls, is a connect timeout per
 * new connection before IPv4 is even tried. The API server here has no IPv6
 * at all, but the bucket, Firebase and the image CDNs do, which is exactly
 * the pattern of "the app opens, then everything with a picture or a video
 * crawls". IPv4 is listed first; IPv6 stays in the list as the fallback.
 *
 * **3. Lookups repeated for every connection.** Answers are kept in memory for
 * [FRESH_MS], and an older answer is still used when both resolvers fail, so
 * a resolver hiccup in the middle of a session costs nothing.
 */
class ResilientDns(
    private val system: Dns = Dns.SYSTEM,
    private val fallback: Dns? = null,
) : Dns {

    private class Entry(val addresses: List<InetAddress>, val at: Long)

    private val cache = ConcurrentHashMap<String, Entry>()

    override fun lookup(hostname: String): List<InetAddress> {
        val now = System.currentTimeMillis()
        val kept = cache[hostname]

        if (kept != null && now - kept.at < FRESH_MS) return kept.addresses

        val resolved = runCatching { race(hostname) }

        resolved.getOrNull()?.takeIf { it.isNotEmpty() }?.let { found ->
            val ordered = preferIpv4(found)
            cache[hostname] = Entry(ordered, now)
            return ordered
        }

        // Both failed. An answer from earlier in the session is very likely
        // still right, and far better than an error screen.
        if (kept != null && now - kept.at < STALE_MS) return kept.addresses

        throw resolved.exceptionOrNull() as? UnknownHostException
            ?: UnknownHostException(hostname).apply { resolved.exceptionOrNull()?.let(::initCause) }
    }

    /** Forget everything, for when the phone changes networks. */
    fun clear() = cache.clear()

    private fun race(hostname: String): List<InetAddress> {
        // An IP literal is not a name and must not be sent to a resolver.
        if (hostname.isIpLiteral()) return system.lookup(hostname)

        val doh = fallback ?: return system.lookup(hostname)

        val completion = ExecutorCompletionService<List<InetAddress>>(pool)
        val systemTask = completion.submit { system.lookup(hostname) }

        var failure: Throwable? = null

        // The system resolver alone, for a moment. On a healthy network it is
        // done long before this and nothing else is sent.
        completion.poll(SYSTEM_HEAD_START_MS, TimeUnit.MILLISECONDS)?.let { done ->
            val result = runCatching { done.get() }
            result.getOrNull()?.takeIf { it.isNotEmpty() }?.let { return it }
            failure = result.exceptionOrNull()
        }

        // Slow or failed: ask the other one too, and take the first answer.
        val dohTask = completion.submit { doh.lookup(hostname) }
        var pending = if (systemTask.isDone) 1 else 2
        val deadline = System.currentTimeMillis() + TOTAL_TIMEOUT_MS

        try {
            while (pending > 0) {
                val left = deadline - System.currentTimeMillis()
                if (left <= 0) break

                val done = completion.poll(left, TimeUnit.MILLISECONDS) ?: break
                pending--

                val result = runCatching { done.get() }
                result.getOrNull()?.takeIf { it.isNotEmpty() }?.let { return it }
                failure = result.exceptionOrNull() ?: failure
            }
        } finally {
            systemTask.cancel(true)
            dohTask.cancel(true)
        }

        throw UnknownHostException("$hostname çözülemedi").apply { failure?.let(::initCause) }
    }

    companion object {
        /**
         * The one instance in the process.
         *
         * Static rather than only injected so the few clients built outside
         * the object graph (the manga reader's tile loader) resolve the same
         * way and share the same answers.
         */
        val shared: ResilientDns by lazy { ResilientDns(Dns.SYSTEM, publicResolvers()) }

        /**
         * DNS-over-HTTPS to two public resolvers, reached by address so the
         * fallback never needs the resolver it stands in for. Two, because a
         * network that filters one public resolver rarely filters both.
         */
        private fun publicResolvers(): Dns {
            val bootstrap = OkHttpClient.Builder()
                .connectTimeout(3, TimeUnit.SECONDS)
                .readTimeout(3, TimeUnit.SECONDS)
                .callTimeout(4, TimeUnit.SECONDS)
                .build()

            fun doh(url: String, vararg ips: String): DnsOverHttps =
                DnsOverHttps.Builder()
                    .client(bootstrap)
                    .url(url.toHttpUrl())
                    .bootstrapDnsHosts(ips.map { InetAddress.getByName(it) })
                    .includeIPv6(true)
                    .build()

            val cloudflare = doh("https://cloudflare-dns.com/dns-query", "1.1.1.1", "1.0.0.1")
            val google = doh("https://dns.google/dns-query", "8.8.8.8", "8.8.4.4")

            return object : Dns {
                override fun lookup(hostname: String): List<InetAddress> =
                    runCatching { cloudflare.lookup(hostname) }.getOrNull()?.takeIf { it.isNotEmpty() }
                        ?: google.lookup(hostname)
            }
        }

        /** How long the system resolver has before a second opinion is asked. */
        const val SYSTEM_HEAD_START_MS = 1_200L

        /** The most a lookup waits altogether. */
        const val TOTAL_TIMEOUT_MS = 8_000L

        /** Answers younger than this are used without asking again. */
        const val FRESH_MS = 10L * 60 * 1000

        /** Answers younger than this are used when nobody can be asked. */
        const val STALE_MS = 6L * 60 * 60 * 1000

        private val threads = AtomicInteger()

        private val pool = Executors.newCachedThreadPool(
            ThreadFactory { task ->
                Thread(task, "animeh-dns-${threads.incrementAndGet()}").apply { isDaemon = true }
            }
        )

        /**
         * IPv4 first, IPv6 after, each in the order it came.
         *
         * Pure, so the rule can be tested without a network.
         */
        fun preferIpv4(addresses: List<InetAddress>): List<InetAddress> {
            val (v4, v6) = addresses.partition { it is Inet4Address }
            return v4 + v6
        }

        private fun String.isIpLiteral(): Boolean =
            contains(':') || all { it.isDigit() || it == '.' }
    }
}
