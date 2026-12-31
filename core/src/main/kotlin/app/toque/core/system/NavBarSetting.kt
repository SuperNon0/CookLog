package app.toque.core.system

/**
 * Barre Retour / Accueil / Applis récentes ajoutée en bas de l'écran pendant l'installation : l'appli
 * « Navigation Bar » (nu.nav.bar), branchée comme service d'accessibilité. La cacher, c'est retirer ce
 * service de la liste d'Android ; les autres services de la liste ne bougent pas. Comme outils/barre.sh.
 */
object NavBarSetting {
    const val PACKAGE = "nu.nav.bar"
    const val SERVICE = "nu.nav.bar/nu.nav.bar.service.NavigationBarService"

    private fun services(current: String?): List<String> =
        current.orEmpty().trim().split(':').filter { it.isNotEmpty() && it != "null" }

    fun shown(current: String?): Boolean = SERVICE in services(current)

    /** Commande root qui montre ou cache la barre ; null si la liste actuelle a une forme inattendue. */
    fun command(current: String?, show: Boolean): String? {
        val others = services(current).filter { it != SERVICE }
        // La liste repart dans une commande : seulement des noms de services, rien d'autre.
        if (others.any { !NAME.matches(it) }) return null
        val list = if (show) others + SERVICE else others
        return if (list.isEmpty()) "settings delete secure enabled_accessibility_services; settings put secure accessibility_enabled 0"
        else "settings put secure enabled_accessibility_services '${list.joinToString(":")}' && settings put secure accessibility_enabled 1"
    }

    private val NAME = Regex("[A-Za-z0-9_.$]+/[A-Za-z0-9_.$]+")
}
