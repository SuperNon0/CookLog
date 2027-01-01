package app.toque.core

import app.toque.core.recipes.SyncProblem
import java.io.IOException
import java.net.UnknownHostException
import javax.net.ssl.SSLHandshakeException
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncProblemTest {
    private val now = 1_798_000_000_000L
    private fun says(e: Throwable, word: String, at: Long = now, connected: Boolean = true) {
        val t = SyncProblem.explain(e, at, connected)
        assertTrue("« $t » devrait parler de « $word »", word in t)
    }

    @Test fun eachCauseHasItsWords() {
        says(IOException("x"), "Wi-Fi", connected = false)
        says(SSLHandshakeException("Chain validation failed"), "date", at = 86_400_000L)
        says(IOException("échec", SSLHandshakeException("Trust anchor not found")), "sécurisée")
        says(UnknownHostException("mc-api.tecpal.com"), "ne trouve pas")
        says(SyncProblem.HttpStatus(403, "réponse 403 du serveur"), "403")
        says(SyncProblem.HttpStatus(503, "réponse 503 du serveur"), "panne")
        says(IllegalStateException("bizarre"), "bizarre")
    }
}
