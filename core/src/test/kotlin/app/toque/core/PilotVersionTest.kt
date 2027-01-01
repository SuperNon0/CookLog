package app.toque.core

import java.io.File
import java.security.MessageDigest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Le pilote moteur contient core/machine, core/protocol et core/smart. La mise à jour intégrée ne
 * remplace un pilote que si son versionCode augmente : ce test échoue quand le code change sans que
 * pilote/versions.txt soit complété.
 */
class PilotVersionTest {
    private val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "pilote/build.gradle.kts").exists() }

    private fun fingerprint(): String {
        val core = "core/src/main/kotlin/app/toque/core"
        val md = MessageDigest.getInstance("SHA-256")
        listOf("pilote/src/main", "commun/src/main", "$core/machine", "$core/protocol", "$core/smart")
            .flatMap { d -> File(root, d).walkTopDown().filter { it.isFile }.toList() }
            .map { it.relativeTo(root).invariantSeparatorsPath to it }.sortedBy { it.first }
            .forEach { (name, f) ->
                md.update(name.toByteArray())
                // Fins de ligne de Windows ignorées, dans les textes seulement.
                md.update(if (f.extension in setOf("kt", "xml", "aidl", "java")) f.readText().replace("\r\n", "\n").toByteArray() else f.readBytes())
            }
        return md.digest().joinToString("") { "%02x".format(it) }.take(16)
    }

    @Test fun pilotVersionFollowsTheCode() {
        val code = Regex("""versionCode = (\d+)""").find(File(root, "pilote/build.gradle.kts").readText())!!.groupValues[1].toInt()
        val lines = File(root, "pilote/versions.txt").readLines().filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split(" ") }
        val codes = lines.map { it[0].toInt() }
        assertTrue("pilote/versions.txt : un numéro par ligne, croissant", codes == codes.distinct().sorted())
        assertEquals("Le code du pilote a changé. Si la version ${codes.last()} est déjà installée quelque part, augmentez versionCode dans " +
            "pilote/build.gradle.kts et ajoutez une ligne à pilote/versions.txt ; sinon, corrigez sa dernière ligne.",
            "$code ${fingerprint()}", lines.last().joinToString(" "))
    }
}
