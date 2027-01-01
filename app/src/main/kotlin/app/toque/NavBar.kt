package app.toque

import android.content.Context
import android.content.Intent
import android.provider.Settings
import app.toque.core.i18n.tr
import app.toque.core.machine.RootShell
import app.toque.core.system.NavBarSetting

/** Cache ou remet la barre du bas (voir [NavBarSetting]). Le choix reste après un redémarrage du robot. */
class NavBar(private val c: Context, private val log: Logbook) {
    private val info get() = try {
        @Suppress("DEPRECATION")
        c.packageManager.getApplicationInfo(NavBarSetting.PACKAGE, 0)
    } catch (_: Exception) {
        null
    }

    /** L'appli de la barre ajoutée pendant l'installation est là, même désactivée. */
    val installed: Boolean get() = info != null

    private fun services(): String? = Settings.Secure.getString(c.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
    private fun policy(): String? = Settings.Global.getString(c.contentResolver, "policy_control")

    val shown: Boolean get() = if (installed) info?.enabled == true && NavBarSetting.shown(services()) else policy() != NavBarSetting.POLICY

    /** À appeler hors du fil principal. Renvoie la raison d'un échec, ou null. */
    fun show(on: Boolean): String? {
        val cmd = NavBarSetting.force(services(), policy(), installed, on) ?: return tr("Réglage d'accessibilité inattendu : rien n'a été changé")
        val r = RootShell.run(cmd, 20_000)
        log.write("barre", (if (on) "remise" else "cachée") + " (appli ${if (installed) "présente" else "absente"}) -> ${r.code} ${r.out.take(120)} ${r.err.take(120)}")
        return if (shown == on) null else tr("Android a refusé : vérifiez l'accès root")
    }

    /** L'écran de l'appli de la barre, null si elle n'en a pas ou est désactivée. */
    fun settings(): Intent? = c.packageManager.getLaunchIntentForPackage(NavBarSetting.PACKAGE)
}
