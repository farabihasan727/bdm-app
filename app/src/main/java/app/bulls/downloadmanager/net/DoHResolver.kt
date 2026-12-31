package app.bulls.downloadmanager.net

import java.io.IOException
import java.net.InetAddress
import java.net.Proxy
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import okhttp3.Dispatcher
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.dnsoverhttps.DnsOverHttps

/** Where site names are looked up. The fixed addresses work even when the phone company blocks the provider's own name. */
enum class DoHProvider(val label: String, val url: String, val addresses: List<String>) {
    OFF("Off", "", emptyList()),
    CLOUDFLARE("Cloudflare (1.1.1.1)", "https://cloudflare-dns.com/dns-query", listOf("1.1.1.1", "1.0.0.1", "2606:4700:4700::1111")),
    GOOGLE("Google (8.8.8.8)", "https://dns.google/dns-query", listOf("8.8.8.8", "8.8.4.4")),
    ADGUARD("AdGuard, also blocks ads", "https://dns.adguard-dns.com/dns-query", listOf("94.140.14.14", "94.140.15.15")),
    QUAD9("Quad9 (9.9.9.9)", "https://dns.quad9.net/dns-query", listOf("9.9.9.9", "149.112.112.112")),
    CUSTOM("Custom address", "", emptyList()),
}

data class DoHConfig(
    val provider: DoHProvider = DoHProvider.OFF,
    val customUrl: String = "",
    /** Also hides the site name in the first packet. See [TlsHello]. */
    val stronger: Boolean = false,
) {
    val url: HttpUrl? get() = if (provider == DoHProvider.CUSTOM) checkedUrl(customUrl) else provider.url.toHttpUrlOrNull()
    val isOn: Boolean get() = provider != DoHProvider.OFF && url != null

    companion object {
        /** Null unless [text] is a full https address. */
        fun checkedUrl(text: String): HttpUrl? = text.trim().toHttpUrlOrNull()?.takeIf { it.isHttps }
    }
}

/**
 * Looks up site names over HTTPS, where the phone company cannot see or change the answer. It is safe to use while DoH is
 * off: then the phone's own DNS answers.
 */
class DoHResolver(
    private val system: Dns = Dns.SYSTEM,
    private val now: () -> Long = { System.nanoTime() / 1_000_000 },
    private val connect: (DoHConfig) -> Dns = ::secureDns,
) : Dns {
    private class Answer(val addresses: List<InetAddress>, val validUntil: Long)

    @Volatile
    private var secure: Dns? = null
    private val answers = ConcurrentHashMap<String, Answer>()
    private val failuresInARow = AtomicInteger()

    @Volatile
    private var pauseUntil = 0L

    fun use(config: DoHConfig) {
        secure = if (config.isOn) connect(config) else null
        forgetAnswers()
    }

    /** After a change of network, old answers can point at servers that are far away or not reachable. */
    fun forgetAnswers() {
        answers.clear()
        failuresInARow.set(0)
        pauseUntil = 0
    }

    override fun lookup(hostname: String): List<InetAddress> {
        val dns = secure ?: return system.lookup(hostname)
        val name = hostname.trimEnd('.').lowercase()
        if (isLocal(name)) return system.lookup(hostname)
        answers[name]?.let { if (now() < it.validUntil) return it.addresses }
        val problem = try {
            if (now() < pauseUntil) UnknownHostException(hostname) else return remember(name, dns.lookup(name), KEEP_MS).also { failuresInARow.set(0) }
        } catch (e: IOException) {
            // A provider that does not answer at all must not make every page wait for the time limit.
            if (!isRealAnswer(e) && failuresInARow.incrementAndGet() >= 3) pauseUntil = now() + PAUSE_MS
            e
        }
        // The provider is not reachable, or it does not know the name. Servers inside the phone company's own network,
        // such as local film servers, are known only to its own DNS.
        return try {
            remember(name, system.lookup(hostname), KEEP_SYSTEM_MS)
        } catch (_: UnknownHostException) {
            throw problem
        }
    }

    private fun remember(name: String, addresses: List<InetAddress>, keepMs: Long): List<InetAddress> {
        if (addresses.isEmpty()) throw UnknownHostException(name)
        if (answers.size >= MAX_ANSWERS) answers.clear()
        answers[name] = Answer(addresses, now() + keepMs)
        return addresses
    }

    /** "This name does not exist" is an answer. A cause below it means that the provider could not be asked. */
    private fun isRealAnswer(e: IOException) =
        generateSequence<Throwable>(e) { it.cause }.all { it is UnknownHostException }

    companion object {
        private const val KEEP_MS = 5 * 60_000L
        private const val KEEP_SYSTEM_MS = 20_000L
        private const val PAUSE_MS = 30_000L
        private const val MAX_ANSWERS = 2_000

        /** Numbers and names without a dot never leave the phone's own network. */
        fun isLocal(name: String): Boolean = '.' !in name || ':' in name || name.all { it.isDigit() || it == '.' } ||
            name.endsWith(".local") || name.endsWith(".lan") || name.endsWith(".localhost")

        /** The time of one lookup in milliseconds, without the first connection. */
        fun measure(config: DoHConfig, connect: (DoHConfig) -> Dns = ::secureDns): Long {
            val dns = connect(config)
            dns.lookup("example.com")
            val start = System.nanoTime()
            dns.lookup("www.wikipedia.org")
            return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start).coerceAtLeast(1)
        }

        private fun secureDns(config: DoHConfig): Dns {
            val url = requireNotNull(config.url)
            val builder = DnsOverHttps.Builder()
                .client(
                    OkHttpClient.Builder()
                        .connectTimeout(3, TimeUnit.SECONDS)
                        .callTimeout(3, TimeUnit.SECONDS)
                        // Never through the app's own proxy: that one waits for this answer.
                        .proxy(Proxy.NO_PROXY)
                        // All lookups go to one server. OkHttp would run only five of them at a time.
                        .dispatcher(Dispatcher().apply { maxRequestsPerHost = 64 })
                        .build(),
                )
                .url(url)
                // IPv4 reaches every site on every network here, and asking twice would make each lookup slower.
                .includeIPv6(false)
                .resolvePrivateAddresses(true)
            if (config.provider == DoHProvider.CUSTOM) {
                // The name of the user's own provider is looked up safely too.
                val helper = secureDns(DoHConfig(DoHProvider.CLOUDFLARE))
                builder.systemDns(object : Dns {
                    override fun lookup(hostname: String) = try {
                        helper.lookup(hostname)
                    } catch (_: UnknownHostException) {
                        Dns.SYSTEM.lookup(hostname)
                    }
                })
            } else {
                builder.bootstrapDnsHosts(config.provider.addresses.map { InetAddress.getByName(it) })
            }
            return builder.build()
        }
    }
}
