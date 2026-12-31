package app.toque

import android.content.Context
import android.provider.Settings
import app.toque.core.i18n.tr
import app.toque.core.machine.RootShell
import app.toque.core.system.NavBarSetting

/** Montre ou cache la barre du bas (voir [NavBarSetting]). Le choix reste après un redémarrage du robot. */
class NavBar(private val c: Context, private val log: Logbook) {
    val installed: Boolean get() = try {
        c.packageManager.getPackageInfo(NavBarSetting.PACKAGE, 0)
        true
    } catch (_: Exception) {
        false
    }

    private fun current(): String? = Settings.Secure.getString(c.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)

    val shown: Boolean get() = NavBarSetting.shown(current())

    /** À appeler hors du fil principal. Renvoie la raison d'un échec, ou null. */
    fun show(on: Boolean): String? {
        val cmd = NavBarSetting.command(current(), on) ?: return tr("Réglage d'accessibilité inattendu : rien n'a été changé")
        val r = RootShell.run(cmd)
        log.write("barre", (if (on) "remise" else "cachée") + " -> ${r.code} ${r.err.take(120)}")
        return if (r.ok && shown == on) null else tr("Android a refusé : vérifiez l'accès root")
    }
}
