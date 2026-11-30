package ru.openchamber.remote.ocremote.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger

/**
 * Поиск сервера OpenChamber в локальной сети.
 *
 * Телефон-точка-доступа и планшет-сервер находятся в одной подсети (/24),
 * поэтому достаточно перебрать адреса подсети по типовым портам OpenChamber.
 */
object Discovery {

    /** Типовые порты: OpenChamber по умолчанию, а также частые варианты. */
    val DEFAULT_PORTS = listOf(38189, 3000, 8080, 4096, 3001)

    /** Имена интерфейсов, которые имеет смысл сканировать (Wi-Fi, точка доступа, Ethernet). */
    private val INTERFACE_PREFIXES = listOf("wlan", "ap", "swlan", "eth", "wifi", "wlan0", "rndis")

    private val SKIP_PREFIXES = listOf("rmnet", "ccmni", "tun", "ppp", "clat", "dummy", "sit")

    /** Все локальные IPv4-адреса устройства. */
    fun localIpv4(): List<String> {
        val result = ArrayList<String>()
        runCatching {
            for (nif in NetworkInterface.getNetworkInterfaces()) {
                if (!nif.isUp || nif.isLoopback) continue
                for (addr in nif.inetAddresses) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress && !addr.isLinkLocalAddress) {
                        addr.hostAddress?.let { result.add(it.substringBefore('%')) }
                    }
                }
            }
        }
        return result
    }

    /** Подсети (/24) для сканирования. */
    fun localSubnets(): List<String> {
        val bases = LinkedHashSet<String>()
        runCatching {
            for (nif in NetworkInterface.getNetworkInterfaces()) {
                val name = nif.name?.lowercase().orEmpty()
                if (!nif.isUp || nif.isLoopback) continue
                if (SKIP_PREFIXES.any { name.startsWith(it) }) continue
                // Сканируем только похожие на локальную сеть интерфейсы.
                if (INTERFACE_PREFIXES.none { name.startsWith(it) }) continue
                for (addr in nif.inetAddresses) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress && !addr.isLinkLocalAddress) {
                        val host = addr.hostAddress?.substringBefore('%') ?: continue
                        val parts = host.split('.')
                        if (parts.size == 4) bases.add(parts.take(3).joinToString("."))
                    }
                }
            }
        }
        // Если ничего не нашли по именам — берём любую пригодную подсеть.
        if (bases.isEmpty()) {
            localIpv4().forEach { host ->
                val parts = host.split('.')
                if (parts.size == 4) bases.add(parts.take(3).joinToString("."))
            }
        }
        return bases.toList()
    }

    /**
     * Сканирует подсети и типовые порты.
     *
     * @param onFound вызывается при находке (в потоке-исполнителе — вызывающий сам
     *                должен переключиться на главный поток для обновления UI)
     * @param onProgress прогресс (обработано, всего)
     */
    suspend fun scan(
        ports: List<Int> = DEFAULT_PORTS,
        concurrency: Int = 64,
        timeoutMs: Int = 700,
        onFound: (String) -> Unit = {},
        onProgress: (Int, Int) -> Unit = { _, _ -> },
    ): List<String> = coroutineScope {
        val own = localIpv4().toHashSet()
        val candidates = ArrayList<Pair<String, Int>>()
        for (base in localSubnets()) {
            for (h in 1..254) {
                val ip = "$base.$h"
                if (ip in own) continue
                for (port in ports) candidates.add(ip to port)
            }
        }
        val total = candidates.size
        if (total == 0) return@coroutineScope emptyList()

        val found = Collections.synchronizedList(ArrayList<String>())
        val done = AtomicInteger(0)
        val sem = Semaphore(concurrency)

        val jobs = candidates.map { (ip, port) ->
            async(Dispatchers.IO) {
                sem.withPermit {
                    val url = "http://$ip:$port"
                    if (OpenChamberClient.probe(url, timeoutMs) is OpenChamberClient.ProbeResult.OpenChamber) {
                        synchronized(found) {
                            if (!found.contains(url)) {
                                found.add(url)
                                onFound(url)
                            }
                        }
                    }
                    val d = done.incrementAndGet()
                    if (d % 20 == 0 || d == total) onProgress(d, total)
                }
            }
        }
        jobs.awaitAll()
        found.sorted()
    }
}
