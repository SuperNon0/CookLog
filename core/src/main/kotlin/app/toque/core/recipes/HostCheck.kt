package app.toque.core.recipes

import app.toque.core.i18n.tr
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket

/**
 * Un site ne répond pas : où ça coince ? L'adresse trouvée pour son nom, puis un essai de connexion
 * à chacune. Rien n'est envoyé, la connexion est refermée aussitôt.
 */
object HostCheck {
    class Result(val addresses: List<InetAddress>, val lookup: String, val tries: List<Pair<InetAddress, String>>) {
        /** Le nom mène au robot lui-même ou à la maison : un filtre (box, AdGuard, Pi-hole…) a remplacé l'adresse. */
        val filtered: Boolean get() = addresses.isNotEmpty() && addresses.all { it.isAnyLocalAddress || it.isLoopbackAddress || it.isSiteLocalAddress || it.isLinkLocalAddress }

        /** Une ligne pour l'écran et le journal : « 130.211.30.106 : Connection refused ». */
        val text: String get() = if (addresses.isEmpty()) lookup else tries.joinToString(" · ") { "${it.first.hostAddress} : ${it.second}" }
    }

    fun run(host: String, port: Int = 443, timeoutMs: Int = 6_000,
            resolve: (String) -> List<InetAddress> = { InetAddress.getAllByName(it).toList() },
            connect: (InetAddress) -> Unit = { a -> Socket().use { it.connect(InetSocketAddress(a, port), timeoutMs) } }): Result {
        val found = try { resolve(host) } catch (e: Exception) { return Result(emptyList(), why(e), emptyList()) }
        return Result(found, "", found.take(4).map { a -> a to try { connect(a); tr("répond") } catch (e: Exception) { why(e) } })
    }

    private fun why(e: Exception): String = e.javaClass.simpleName + (e.message?.let { ", " + it.take(120) } ?: "")
}
