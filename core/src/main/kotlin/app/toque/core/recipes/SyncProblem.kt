package app.toque.core.recipes

import app.toque.core.i18n.tr
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/** Pourquoi la synchro des recettes a échoué, dit avec ce qu'il y a à faire. */
object SyncProblem {
    class HttpStatus(val code: Int, message: String) : IOException(message)

    /** 1er janvier 2026 : une horloge en dessous n'a pas été remise à l'heure depuis le démarrage. */
    private const val PLAUSIBLE_MS = 1_767_225_600_000L

    fun explain(e: Throwable, nowMs: Long, connected: Boolean, check: HostCheck.Result? = null): String {
        val causes = generateSequence(e) { it.cause }.take(8).toList()
        val status = causes.firstNotNullOfOrNull { it as? HttpStatus }
        val plain = when {
            !connected -> tr("Le robot n'est pas connecté au Wi-Fi.")
            // Avant le reste : avec une mauvaise date, toute connexion sécurisée échoue.
            nowMs < PLAUSIBLE_MS -> tr("Le robot n'a pas la bonne date, donc le site refuse la connexion. Laissez-le se mettre à l'heure par le Wi-Fi, puis réessayez.")
            status != null && status.code == 429 -> tr("Le site de recettes demande d'attendre : réessayez dans une heure.")
            status != null && status.code >= 500 -> tr("Le site de recettes est en panne (réponse %d) : réessayez plus tard.", status.code)
            status != null -> tr("Le site de recettes a refusé la demande (réponse %d). Il a peut-être changé : notez ce numéro.", status.code)
            check != null && check.filtered -> tr("Le réseau de la maison bloque le site de recettes : mc-api.tecpal.com y mène à une fausse adresse. Autorisez mc-api.tecpal.com dans la box ou le filtre (AdGuard, Pi-hole…), puis réessayez.")
            causes.any { it is UnknownHostException } -> tr("Le robot ne trouve pas le site de recettes : pas d'Internet, ou adresse mc-api.tecpal.com bloquée par la box.")
            causes.any { it is SSLException } -> tr("La connexion sécurisée au site de recettes a échoué. Le détail est dans Outils, Journal.")
            causes.any { it is SocketTimeoutException || it is ConnectException || it is NoRouteToHostException } ->
                tr("Le site de recettes ne répond pas : réessayez plus tard, ou vérifiez Internet.")
            else -> tr("Synchronisation impossible : %s", e.message ?: e.toString())
        }
        // L'erreur exacte reste à l'écran : « ne répond pas » seul ne dit pas où chercher.
        if (!connected || nowMs < PLAUSIBLE_MS || status != null) return plain
        val last = causes.last()
        val exact = last.javaClass.simpleName + (last.message?.let { ", " + it.take(160) } ?: "")
        return plain + "\n" + tr("Détail : %s", exact) + (check?.text?.takeIf { it.isNotEmpty() }?.let { "\n" + it } ?: "")
    }
}
