package app.rimokon.core

import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Looks for Rimokon Server and Beefweb on their default ports, on the local /24 networks only. */
object Discovery {
    class Found(val server: Server, val title: String, val needsPassword: Boolean)

    /** Blocks until the scan is over (a few seconds). */
    fun scan(onFound: (Found) -> Unit) {
        val pool = Executors.newFixedThreadPool(128)
        for (host in localAddresses().flatMap(::neighbours).distinct()) {
            pool.execute { probe(host)?.let(onFound) }
        }
        pool.shutdown()
        if (!pool.awaitTermination(20, TimeUnit.SECONDS)) pool.shutdownNow()
    }

    private fun localAddresses(): List<String> = try {
        NetworkInterface.getNetworkInterfaces().asSequence()
            .filter { it.isUp && !it.isLoopback && !it.isPointToPoint }
            .flatMap { it.inetAddresses.asSequence() }
            .filter { it is Inet4Address && it.isSiteLocalAddress }
            .mapNotNull { it.hostAddress }
            .toList()
    } catch (e: Exception) {
        emptyList()
    }

    internal fun neighbours(address: String): List<String> {
        val prefix = address.substringBeforeLast('.')
        return (1..254).map { "$prefix.$it" }.filter { it != address }
    }

    /** Beefweb can do less, so it only counts where there is no Rimokon Server. */
    internal fun probe(host: String, ports: List<Int> = listOf(Server.DEFAULT_PORT, Server.BEEFWEB_PORT)): Found? =
        ports.firstNotNullOfOrNull { probe(host, it) }

    internal fun probe(host: String, port: Int): Found? {
        try {
            Socket().use { it.connect(InetSocketAddress(host, port), 700) }
        } catch (e: Exception) {
            return null
        }
        val server = Server("http://$host:$port/")
        return try {
            Found(server, BeefwebClient(server).playerState().playerTitle, false)
        } catch (e: ApiException) {
            if (e.status == 401) Found(server, "", true) else null
        } catch (e: Exception) {
            null
        }
    }
}
