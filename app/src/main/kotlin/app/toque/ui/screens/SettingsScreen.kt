package app.toque.ui.screens

import android.content.Intent
import android.graphics.drawable.ColorDrawable
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.TextView
import app.toque.Prefs
import app.toque.TimeSync
import app.toque.core.i18n.I18n
import app.toque.core.i18n.tr
import app.toque.core.machine.TemperatureTable
import app.toque.core.machine.RootShell
import app.toque.core.machine.Snapshot
import app.toque.core.time.ZoneLookup
import app.toque.core.update.Release
import app.toque.recipes.FileImport
import app.toque.recipes.LidlSync
import app.toque.recipes.OnlineSync
import app.toque.recipes.WebEditor
import app.toque.ui.Aide
import app.toque.ui.Form
import app.toque.ui.Icon
import app.toque.ui.Qr
import app.toque.ui.LogoView
import app.toque.ui.MainActivity
import app.toque.ui.Screen
import app.toque.ui.Section
import app.toque.ui.Ui
import app.toque.ui.tap
import app.toque.update.Updater
import app.toque.ui.KnobLight

class SettingsScreen(a: MainActivity) : Screen(a) {
    override val title = tr("Réglages")
    override val section = Section.SETTINGS
    private class Page(val title: String, val icon: Icon.Kind, val content: LinearLayout)
    private val pages = ArrayList<Page>()
    private var page = 0
    private lateinit var menu: LinearLayout
    private lateinit var pageBox: FrameLayout
    private lateinit var modeRow: LinearLayout
    private lateinit var twinBox: LinearLayout
    private lateinit var host: EditText
    private lateinit var port: EditText
    private lateinit var serialBox: LinearLayout
    private lateinit var serialDeviceField: EditText
    private lateinit var syncText: TextView
    private lateinit var bowlText: TextView
    private lateinit var linkText: TextView
    private lateinit var timeText: TextView
    private var settingTime = false
    private var mode = a.prefs.mode
    private var syncing = false

    private enum class Upd { IDLE, CHECKING, UP_TO_DATE, AVAILABLE, DOWNLOADING, INSTALLING, ERROR }
    private val updater by lazy { Updater(a) }
    private lateinit var updText: TextView
    private lateinit var updButtons: LinearLayout
    private lateinit var updLogo: LogoView
    private lateinit var syncLogo: LogoView
    private var upd = Upd.IDLE
    private var release: Release? = null
    private var updMessage = ""
    private var updPercent = 0

    override fun build(): View {
        val root = Ui.horizontal(c, Gravity.TOP)
        root.setPadding(Ui.u(24), Ui.u(2), Ui.u(22), Ui.u(16))
        menu = Ui.vertical(c)
        root.addView(Ui.scroll(c, menu), LinearLayout.LayoutParams(Ui.u(220), Ui.MATCH).apply { rightMargin = Ui.u(18) })
        pageBox = FrameLayout(c)
        pageBox.background = Ui.carte()
        Ui.lift(pageBox)
        root.addView(pageBox, LinearLayout.LayoutParams(0, Ui.MATCH, 1f))

        // ---- Affichage
        val display = section(tr("Affichage et sons"), Icon.Kind.SLIDERS)
        display.addView(Aide.avec(c, Ui.label(c, tr("Thème"), Ui.TEXT2, 12f),
            tr("Clair et chaleureux pour la journée, sombre et raffiné le soir. En automatique, l'appli passe au clair à 7 h et au sombre à 20 h.")))
        val themes = listOf(Ui.Theme.LIGHT, Ui.Theme.DARK, Ui.Theme.AUTO)
        val current = Ui.Theme.of(a.prefs.theme)
        display.addView(Ui.segmented(c, listOf(null to tr("Clair"), null to tr("Sombre"), Icon.Kind.CLOCK to tr("Automatique")),
            themes.indexOf(current), 44) { i ->
            val t = themes[i]
            if (t != Ui.Theme.of(a.prefs.theme)) {
                a.prefs.theme = t.key
                a.applyTheme()
            }
        }, Ui.lp(Ui.WRAP, Ui.WRAP))
        // Couleur (les 5 d'Encre, comme sur les sites)
        display.addView(Ui.label(c, tr("Couleur"), Ui.TEXT2, 12f), Ui.lp(t = 22, b = 8))
        val couleurs = Ui.horizontal(c)
        for (x in Ui.Accent.values()) {
            val on = x == Ui.accent
            val past = Ui.horizontal(c)
            past.setPadding(Ui.u(12), 0, Ui.u(14), 0)
            past.minimumHeight = Ui.u(46)
            past.background = Ui.pressable(Ui.round(if (on) Ui.ACCENT_SOFT else 0, Ui.R_BOUTON, if (on) Ui.ACCENT else Ui.STROKE, if (on) 2f else 1f), Ui.R_BOUTON)
            past.addView(View(c).apply { background = Ui.round(x.couleur(Ui.dark), 9f) }, LinearLayout.LayoutParams(Ui.u(18), Ui.u(18)).apply { rightMargin = Ui.u(8) })
            past.addView(Ui.text(c, tr(x.nom), 15.5f, Ui.TEXT, Ui.MEDIUM))
            past.isClickable = true
            past.contentDescription = tr(x.nom)
            past.tap {
                if (x != Ui.accent) {
                    a.prefs.accent = x.key
                    a.applyTheme()
                }
            }
            couleurs.addView(past, Ui.lp(Ui.WRAP, Ui.WRAP, r = 8))
        }
        display.addView(couleurs, Ui.lp(Ui.WRAP, Ui.WRAP))
        // Langue (titre bilingue : trouvable quelle que soit la langue affichée)
        display.addView(Ui.label(c, "Langue · Language", Ui.TEXT2, 12f), Ui.lp(t = 22, b = 8))
        val options = listOf(I18n.AUTO to tr("Automatique (langue du système)")) + I18n.languages.map { it.code to it.name }
        display.addView(dropdown(options, a.prefs.language) { code ->
            a.prefs.language = code
            a.applyLanguage()
        }, Ui.lp(Ui.MATCH, Ui.u(54)))
        // Mise en veille de l'écran
        display.addView(Aide.avec(c, Ui.label(c, tr("Mise en veille de l'écran"), Ui.TEXT2, 12f),
            tr("Sans cuisson en cours, l'écran passe en veille après ce délai : grande horloge le jour, noir de 23 h à 7 h. Touchez l'écran ou tournez la molette pour le rallumer.")), Ui.lp(t = 14))
        val sleepChoices = listOf(0, 2, 5, 10, 30)
        val sleepNow = sleepChoices.indexOf(a.prefs.screenSleepMin).let { if (it < 0) 2 else it }
        display.addView(Ui.segmented(c, sleepChoices.map { m -> null to (if (m == 0) tr("Jamais") else tr("%d min", m)) },
            sleepNow, 44) { i -> a.prefs.screenSleepMin = sleepChoices[i] }, Ui.lp(Ui.WRAP, Ui.WRAP))
        display.addView(Ui.label(c, tr("Pendant la veille"), Ui.TEXT2, 12f), Ui.lp(t = 16, b = 8))
        display.addView(Ui.segmented(c, listOf(null to tr("Grande horloge"), null to tr("Écran noir")), if (a.prefs.sleepClock) 0 else 1, 44) { i -> a.prefs.sleepClock = i == 0 },
            Ui.lp(Ui.WRAP, Ui.WRAP))
        // Anneau de la molette
        display.addView(Ui.label(c, tr("Molette"), Ui.TEXT2, 12f), Ui.lp(t = 24, b = 4))
        display.addView(Aide.avec(c, toggle(tr("Couleurs sur la molette"), a.prefs.knobColours) {
            a.prefs.knobColours = it
            a.refreshKnob()
        }, tr("Rouge : un problème. Orange : en pause. Vert : à vous de jouer. Cyan : en cours."), large = true))
        display.addView(Ui.label(c, tr("Molette pendant la veille"), Ui.TEXT2, 12f), Ui.lp(t = 16, b = 8))
        val knobModes = listOf("normal", "veilleuse", "eteint")
        display.addView(Ui.segmented(c, listOf(null to tr("Normale"), null to tr("Veilleuse"), null to tr("Éteinte")),
            knobModes.indexOf(a.prefs.knobStandby).let { if (it < 0) 1 else it }, 44) { i -> a.prefs.knobStandby = knobModes[i] },
            Ui.lp(Ui.WRAP, Ui.WRAP))
        display.addView(Ui.label(c, tr("Sons"), Ui.TEXT2, 12f), Ui.lp(t = 24, b = 4))
        display.addView(toggle(tr("Sons"), a.prefs.sound) { a.prefs.sound = it }, Ui.lp(t = 6))
        display.addView(toggle(tr("Son des touches"), a.prefs.keySound) { a.prefs.keySound = it }, Ui.lp(t = 12))
        display.addView(volumeRow(), Ui.lp(t = 12))
        val reload = Ui.horizontal(c)
        reload.addView(Ui.button(c, tr("Recharger les sons"), height = 48, textSize = 16f) {
            a.sounds.load()
            a.toast(if (a.sounds.custom.isEmpty()) tr("Sons de l'appli") else tr("Sons personnels : %d").format(a.sounds.custom.size), Ui.OK)
        })
        reload.addView(Aide.bouton(c) { soundsInfo(a.sounds.custom.size) }, LinearLayout.LayoutParams(Ui.u(44), Ui.u(44)).apply { leftMargin = Ui.u(4) })
        display.addView(reload, Ui.lp(t = 12))

        // ---- Machine
        val machine = section(tr("Machine"), Icon.Kind.POT)
        modeRow = Ui.horizontal(c)
        machine.addView(modeRow, Ui.lp(t = 4))
        twinBox = Ui.horizontal(c)
        host = field(a.prefs.twinHost, tr("Hôte"))
        port = field(a.prefs.twinPort.toString(), "Port").apply { inputType = InputType.TYPE_CLASS_NUMBER }
        twinBox.addView(host, LinearLayout.LayoutParams(0, Ui.u(58), 1f).apply { rightMargin = Ui.u(10) })
        twinBox.addView(port, LinearLayout.LayoutParams(Ui.u(120), Ui.u(58)))
        machine.addView(twinBox, Ui.lp(t = 12))
        serialBox = Ui.horizontal(c)
        serialDeviceField = field(a.prefs.serialDevice, "/dev/ttyS2, /dev/ttyMT1…")
        serialBox.addView(serialDeviceField, LinearLayout.LayoutParams(Ui.MATCH, Ui.u(58)))
        machine.addView(serialBox, Ui.lp(t = 12))
        linkText = Ui.text(c, "", 16f, Ui.TEXT2).apply { setLineSpacing(0f, 1.15f) }
        machine.addView(linkText, Ui.lp(t = 12))
        machine.addView(Ui.button(c, tr("Appliquer"), Ui.Style.PRIMARY, Icon.Kind.CHECK, height = 58) { applyMode() }, Ui.lp(Ui.WRAP, Ui.WRAP, t = 14))
        renderModes()

        // ---- Home Assistant
        val ha = section(tr("Home Assistant"), Icon.Kind.HOME,
            tr("Envoie l'état du robot à Home Assistant en MQTT : état, programme, température, vitesse, poids, temps restant, couvercle, alerte. " + "Les capteurs apparaissent tout seuls (découverte MQTT). Lecture seule : rien ne peut démarrer le robot à distance."))
        var mqttOn = a.prefs.mqttEnabled
        ha.addView(toggle(tr("Envoyer l'état en MQTT"), mqttOn) { mqttOn = it })
        val mqttRow = Ui.horizontal(c)
        val mqttHost = field(a.prefs.mqttHost, tr("Serveur MQTT (ex. 192.168.1.10)"))
        val mqttPort = field(a.prefs.mqttPort.toString(), "Port").apply { inputType = InputType.TYPE_CLASS_NUMBER }
        mqttRow.addView(mqttHost, LinearLayout.LayoutParams(0, Ui.u(58), 1f).apply { rightMargin = Ui.u(10) })
        mqttRow.addView(mqttPort, LinearLayout.LayoutParams(Ui.u(120), Ui.u(58)))
        ha.addView(mqttRow, Ui.lp(t = 12))
        val credRow = Ui.horizontal(c)
        val mqttUser = field(a.prefs.mqttUser, tr("Utilisateur"))
        val mqttPass = field(a.prefs.mqttPassword, tr("Mot de passe")).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        credRow.addView(mqttUser, LinearLayout.LayoutParams(0, Ui.u(58), 1f).apply { rightMargin = Ui.u(10) })
        credRow.addView(mqttPass, LinearLayout.LayoutParams(0, Ui.u(58), 1f))
        ha.addView(credRow, Ui.lp(t = 10))
        val mqttTopic = field(a.prefs.mqttTopic, tr("Sujet (camybrith)"))
        ha.addView(mqttTopic, Ui.lp(Ui.MATCH, Ui.u(58), t = 10))
        val mqttStatus = Ui.text(c, a.app.homeAssistant.status, 15f, Ui.TEXT2).apply { setLineSpacing(0f, 1.1f) }
        ha.addView(mqttStatus, Ui.lp(t = 10))
        a.app.homeAssistant.listener = { mqttStatus.text = it }
        ha.addView(Ui.button(c, tr("Enregistrer"), Ui.Style.PRIMARY, Icon.Kind.CHECK, height = 54) {
            a.prefs.mqttEnabled = mqttOn
            a.prefs.mqttHost = mqttHost.text.toString().trim()
            a.prefs.mqttPort = mqttPort.text.toString().trim().toIntOrNull() ?: 1883
            a.prefs.mqttUser = mqttUser.text.toString().trim()
            a.prefs.mqttPassword = mqttPass.text.toString()
            a.prefs.mqttTopic = mqttTopic.text.toString().trim().trimEnd('/').ifEmpty { "camybrith" }
            a.app.homeAssistant.restart()
            a.toast(if (mqttOn) tr("Home Assistant : réglages enregistrés") else tr("Envoi MQTT arrêté"), Ui.OK)
        }, Ui.lp(Ui.WRAP, Ui.WRAP, t = 12))

        // ---- Sécurité
        val safety = section(tr("Sécurité"), Icon.Kind.WARNING)
        safety.addView(toggle(tr("Exiger la détection du bol"), a.prefs.requireBowl) { on ->
            a.prefs.requireBowl = on
            a.machine.reconfigure { a.refusal(it) }
        })
        bowlText = Ui.text(c, "", 15f, Ui.TEXT3).apply { setLineSpacing(0f, 1.1f) }
        safety.addView(bowlText, Ui.lp(t = 6))
        safety.addView(Aide.avec(c, toggle(tr("Montée progressive de la vitesse si le contenu est chaud"), a.prefs.hotRamp) { on ->
            a.prefs.hotRamp = on
            a.machine.reconfigure { a.refusal(it) }
        }, tr("À partir de 60 °C, la lame atteint sa vitesse en 2 à 3 secondes pour éviter les projections. À froid, elle y va directement."), large = true), Ui.lp(t = 10))
        safety.addView(Aide.avec(c, toggle(tr("Enchaîner les étapes machine des recettes"), a.prefs.chainSteps) { a.prefs.chainSteps = it },
            tr("Les réglages qui se suivent sans geste à faire entre eux partent ensemble d'un seul appui sur Lancer : la lame passe directement à la vitesse et à la température suivantes."), large = true), Ui.lp(t = 10))

        // ---- Date et heure
        val time = section(tr("Date et heure"), Icon.Kind.CLOCK)
        val zones = listOf(ZoneLookup.AUTO to tr("Automatique (d'après la connexion Internet)")) +
            (ZoneLookup.COMMON + listOf(TimeSync.current(), a.prefs.timeZone))
                .filter { it != ZoneLookup.AUTO }.distinct().map { it to it.replace('_', ' ') }
        time.addView(dropdown(zones, a.prefs.timeZone) { z ->
            a.prefs.timeZone = z
            setClock()
        }, Ui.lp(Ui.MATCH, Ui.u(58), t = 4))
        timeText = Ui.text(c, "", 16f, Ui.TEXT2).apply { setLineSpacing(0f, 1.15f) }
        time.addView(timeText, Ui.lp(t = 10))
        time.addView(Ui.button(c, tr("Mettre à l'heure"), Ui.Style.SECONDARY, Icon.Kind.SYNC, height = 52) { setClock() },
            Ui.lp(Ui.WRAP, Ui.WRAP, t = 10))
        refreshTime()

        // ---- Recettes Lidl
        val lidl = section(tr("Recettes Lidl"), Icon.Kind.SYNC,
            tr("CookLog télécharge lui-même les recettes officielles du %s sur monsieur-cuisine.com (sans compte).", a.prefs.activeRobot.label))
        syncText = Ui.text(c, "", 16f, Ui.TEXT)
        syncLogo = LogoView(c, boucle = true)
        lidl.addView(attente(syncLogo, syncText), Ui.lp(t = 4))
        val b1 = Ui.horizontal(c)
        b1.addView(Ui.button(c, tr("Synchroniser"), Ui.Style.PRIMARY, Icon.Kind.SYNC, height = 58) { sync(online = true) }, Ui.lp(Ui.WRAP, Ui.WRAP, r = 10))
        lidl.addView(b1, Ui.lp(t = 12))
        val b2 = Ui.horizontal(c)
        b2.addView(Ui.button(c, tr("Importer de l'appli d'origine"), Ui.Style.SECONDARY, height = 52) { sync(online = false) }, Ui.lp(Ui.WRAP, Ui.WRAP, r = 10))
        b2.addView(Ui.button(c, tr("Ouvrir l'appli d'origine"), Ui.Style.GHOST, Icon.Kind.LINK, height = 52) { a.openVendorApp() })
        b2.addView(Aide.bouton(c, tr("Autre source : les recettes déjà présentes dans l'appli d'origine du robot (remplacent celles du site).")),
            LinearLayout.LayoutParams(Ui.u(44), Ui.u(44)).apply { leftMargin = Ui.u(4) })
        lidl.addView(b2, Ui.lp(t = 12))
        lidl.addView(toggle(tr("Synchro automatique chaque nuit"), a.prefs.autoSync) { a.prefs.autoSync = it }, Ui.lp(t = 10))

        // ---- RecipeLog
        recipeLogPage = pages.size
        recipeLogBox = Ui.vertical(c)
        section(tr("RecipeLog"), Icon.Kind.PLATE,
            tr("Le robot va chercher les recettes du dossier CookLog de votre site RecipeLog et en garde une copie : elles marchent sans Internet.")).addView(recipeLogBox)
        paintRecipeLog()

        // ---- Recettes d'autres robots
        val other = section(tr("Recettes d'autres robots"), Icon.Kind.SYNC,
            tr("Vos propres recettes écrites pour un autre robot (fichier JSON, réglages du type « 10 s/vitesse 5 ») ou au format CookLog déposées dans %s sont converties pour le Monsieur Cuisine Smart : vitesses, températures, Varoma en vapeur, pétrin en malaxage. Les réglages modifiés sont à vérifier avant de lancer.", "Android/data/${c.packageName}/files/import/"))
        val imp = FileImport(a, a.app.recipes, a.app.log)
        val importText = Ui.text(c, "", 16f, Ui.TEXT)
        fun paintImport() {
            val n = imp.pending().size
            importText.text = when {
                FileImport.isRunning -> tr("Import en cours… (une à deux minutes)")
                n == 0 -> tr("Aucun fichier en attente")
                else -> tr("Fichiers en attente : %d", n)
            }
        }
        paintImport()
        val importLogo = LogoView(c, boucle = true).apply { visibility = if (FileImport.isRunning) View.VISIBLE else View.GONE }
        other.addView(attente(importLogo, importText), Ui.lp(t = 4))
        other.addView(Ui.button(c, tr("Importer les recettes"), Ui.Style.SECONDARY, Icon.Kind.SYNC, height = 52) {
            importText.text = tr("Import en cours… (une à deux minutes)")
            importLogo.visibility = if (a.snapshot.busy) View.GONE else View.VISIBLE
            Thread {
                val r = imp.run()
                view.post {
                    importLogo.visibility = View.GONE
                    paintImport()
                    a.toast(r.message, if (r.bad == 0) Ui.OK else Ui.WARN)
                }
            }.start()
        }, Ui.lp(Ui.WRAP, Ui.WRAP, t = 10))

        // ---- Éditeur de recettes web
        val editor = section(tr("Éditeur de recettes"), Icon.Kind.BOOK,
            tr("Écrivez vos recettes depuis un ordinateur, une tablette ou un téléphone sur le même réseau Wi-Fi : ouvrez l'adresse ci-dessous dans un navigateur et saisissez le code. Les recettes enregistrées arrivent dans l'appli, converties pour le Monsieur Cuisine Smart."))
        val editorText = Ui.text(c, "", 17f, Ui.TEXT).apply { setLineSpacing(0f, 1.2f) }
        val editorKey = Ui.text(c, "", 34f, Ui.ACCENT).apply { typeface = Ui.MONO; letterSpacing = 0.08f }
        val editorQr = android.widget.ImageView(c).apply { visibility = View.GONE }
        fun paintEditor() {
            val urls = if (a.prefs.editorEnabled && WebEditor.running && WebEditor.error.isEmpty()) WebEditor.addresses() else emptyList()
            editorText.text = when {
                !a.prefs.editorEnabled -> tr("Éditeur arrêté")
                WebEditor.error.isNotEmpty() -> tr("Démarrage impossible : %s", WebEditor.error)
                !WebEditor.running -> tr("Démarrage…")
                urls.isEmpty() -> tr("Aucun réseau : connectez le robot au Wi-Fi")
                else -> tr("Scannez le QR code avec votre téléphone, ou ouvrez sur un appareil du même Wi-Fi :") + "\n" + urls.joinToString("\n")
            }
            editorKey.text = if (urls.isNotEmpty()) a.prefs.editorCode else ""
            editorKey.visibility = if (urls.isNotEmpty()) View.VISIBLE else View.GONE
            // Le QR code ouvre la page et porte la clé après « # » : elle ne part pas dans l'adresse.
            val qr = urls.firstOrNull()?.let { Qr.bitmap(it + "/#k=" + a.prefs.editorCode, Ui.u(220)) }
            editorQr.setImageBitmap(qr)
            editorQr.visibility = if (qr != null) View.VISIBLE else View.GONE
        }
        val refresh = { view.post { paintEditor() }; Unit }
        editor.addView(toggle(tr("Activer l'éditeur sur le réseau local"), a.prefs.editorEnabled) {
            a.prefs.editorEnabled = it
            paintEditor()
            WebEditor.apply(a.app) { refresh() }
        }, Ui.lp(t = 10))
        paintEditor()
        val editorRow = Ui.horizontal(c)
        editorRow.addView(editorQr, LinearLayout.LayoutParams(Ui.u(220), Ui.u(220)).apply { rightMargin = Ui.u(20) })
        val editorInfo = Ui.vertical(c)
        editorInfo.addView(editorText)
        editorInfo.addView(Ui.text(c, tr("Clé d'accès"), 13f, Ui.TEXT3), Ui.lp(t = 12))
        editorInfo.addView(editorKey)
        editorRow.addView(editorInfo, LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
        editor.addView(editorRow, Ui.lp(t = 10))
        editor.addView(Ui.button(c, tr("Nouvelle clé"), Ui.Style.SECONDARY, Icon.Kind.SYNC, height = 52) {
            a.prefs.newEditorCode()
            paintEditor()
        }, Ui.lp(Ui.WRAP, Ui.WRAP, t = 10))
        editor.addView(Ui.text(c, tr("Une nouvelle clé déconnecte les navigateurs déjà connectés. Après 10 mauvaises clés, l'accès se bloque une minute. Sur le réseau local, la clé circule en clair : n'activez l'éditeur que sur le Wi-Fi de la maison."),
            14f, Ui.TEXT3).apply { setLineSpacing(0f, 1.1f) }, Ui.lp(t = 10))

        // ---- Mises à jour
        val updates = section(tr("Mises à jour"), Icon.Kind.INFO)
        updText = Ui.text(c, "", 16f, Ui.TEXT2).apply { setLineSpacing(0f, 1.15f) }
        updLogo = LogoView(c, boucle = true)
        updates.addView(attente(updLogo, updText))
        updButtons = Ui.horizontal(c)
        updates.addView(updButtons, Ui.lp(t = 12))
        updates.addView(Aide.avec(c, toggle(tr("Recevoir les bêtas"), a.prefs.betaUpdates) { on ->
            a.prefs.betaUpdates = on
            a.prefs.lastUpdateCheck = 0L
            if (upd != Upd.DOWNLOADING && upd != Upd.INSTALLING) { release = null; upd = Upd.IDLE; renderUpdate() }
        }, tr("Versions de test, publiées avant les versions publiques. Elles peuvent contenir des erreurs : à réserver aux essais."), large = true), Ui.lp(t = 14))
        Updater.onInstallError = { msg -> updateFailed(msg) }
        renderUpdate()

        // ---- Outils
        val tools = section(tr("Outils"), Icon.Kind.SETTINGS)
        tools.addView(link(tr("Diagnostic de la base moteur")) { a.push(DiagnosticsScreen(a)) })
        tools.addView(link(tr("Bouton rotatif")) { a.push(KnobScreen(a)) })
        tools.addView(link(tr("Journal")) { a.push(LogScreen(a)) })
        tools.addView(link(tr("Paramètres Android")) { a.openAndroidSettings() })
        tools.addView(link(tr("Revenir à l'appli d'origine")) { restoreVendor() })
        val version = try { a.packageManager.getPackageInfo(a.packageName, 0).versionName } catch (_: Exception) { "?" }
        tools.addView(Ui.text(c, tr("CookLog %s · d'après Camybrith Cooking et le Monsieur Cuisine Developer SDK (licence MIT). " +
            "Projet indépendant, non affilié à Lidl ni à SilverCrest.", version), 14f, Ui.TEXT3).apply { setLineSpacing(0f, 1.1f) }, Ui.lp(t = 12))

        renderMenu()
        return root
    }

    /** Une page de réglages : une entrée dans le menu de gauche, son contenu à droite. */
    private fun section(title: String, icon: Icon.Kind, aide: String = ""): LinearLayout {
        val content = Ui.vertical(c)
        content.setPadding(Ui.u(24), Ui.u(20), Ui.u(24), Ui.u(24))
        val head = Ui.horizontal(c)
        head.addView(Ui.badge(c, icon, Ui.ACCENT, Ui.ACCENT_SOFT, 40), LinearLayout.LayoutParams(Ui.u(40), Ui.u(40)).apply { rightMargin = Ui.u(12) })
        head.addView(Ui.title(c, title, 24f))
        if (aide.isNotEmpty()) head.addView(Aide.bouton(c, aide), LinearLayout.LayoutParams(Ui.u(44), Ui.u(44)).apply { leftMargin = Ui.u(4) })
        content.addView(head, Ui.lp(b = 14))
        pages += Page(title, icon, content)
        return content
    }

    /** Un état, avec le logo qui se dessine à côté tant qu'on attend. */
    private fun attente(logo: LogoView, texte: TextView): LinearLayout {
        val row = Ui.horizontal(c)
        row.addView(logo, LinearLayout.LayoutParams(Ui.u(72), Ui.u(72)).apply { rightMargin = Ui.u(16) })
        row.addView(texte, LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
        return row
    }

    /** Le logo s'anime pendant une synchro ou une mise à jour, jamais pendant une cuisson. */
    private fun refreshLogos() {
        val libre = !a.snapshot.busy
        syncLogo.visibility = if (syncing && libre) View.VISIBLE else View.GONE
        val charge = upd == Upd.CHECKING || upd == Upd.DOWNLOADING || upd == Upd.INSTALLING
        updLogo.visibility = if (charge && libre) View.VISIBLE else View.GONE
    }

    // ------------------------------------------------------------------ RecipeLog

    private var recipeLogPage = 0
    private lateinit var recipeLogBox: LinearLayout
    private var unsubLink: (() -> Unit)? = null
    /** Adresse en cours de frappe : gardée quand la page se redessine. */
    private var typedSite: String? = null

    fun showRecipeLog() {
        view
        page = recipeLogPage
        renderMenu()
    }

    private fun paintRecipeLog() {
        val link = a.app.recipeLog
        val box = recipeLogBox
        box.removeAllViews()
        fun say(t: String, color: Int = Ui.TEXT2, size: Float = 16f, top: Int = 10) =
            box.addView(Ui.text(c, t, size, color).apply { setLineSpacing(0f, 1.18f) }, Ui.lp(t = top))
        val pairing = link.pairing
        if (pairing != null && pairing.code.isNotEmpty()) {
            val row = Ui.horizontal(c, Gravity.TOP)
            val qr = android.widget.ImageView(c)
            qr.setImageBitmap(Qr.bitmap(pairing.url, Ui.u(230)))
            row.addView(qr, LinearLayout.LayoutParams(Ui.u(230), Ui.u(230)).apply { rightMargin = Ui.u(24) })
            val col = Ui.vertical(c)
            col.addView(Ui.text(c, tr("Scannez ce code avec l'appareil photo de votre téléphone, puis acceptez dans RecipeLog."), 18f, Ui.TEXT).apply { setLineSpacing(0f, 1.18f) })
            col.addView(Ui.text(c, tr("Site : %s", pairing.site.name), 16f, Ui.TEXT2), Ui.lp(t = 12))
            col.addView(Ui.text(c, tr("Code à vérifier"), 13f, Ui.TEXT3), Ui.lp(t = 16))
            col.addView(Ui.text(c, pairing.code, 34f, Ui.ACCENT).apply { typeface = Ui.MONO; letterSpacing = 0.08f })
            col.addView(Ui.text(c, tr("Valable 5 minutes, une seule fois."), 15f, Ui.TEXT3), Ui.lp(t = 8))
            row.addView(col, LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
            box.addView(row)
            box.addView(Ui.button(c, tr("Annuler"), Ui.Style.GHOST, height = 52) { link.cancelPairing() }, Ui.lp(Ui.WRAP, Ui.WRAP, t = 16))
            return
        }
        if (pairing != null && !pairing.failed) {
            box.addView(attente(LogoView(c, boucle = !a.snapshot.busy), Ui.text(c, pairing.message, 18f, Ui.TEXT).apply { setLineSpacing(0f, 1.18f) }))
            box.addView(Ui.button(c, tr("Annuler"), Ui.Style.GHOST, height = 52) { link.cancelPairing() }, Ui.lp(Ui.WRAP, Ui.WRAP, t = 16))
            return
        }
        if (pairing == null && link.linked && !link.cut) {
            say(tr("Relié à %s", link.siteName), Ui.TEXT, 20f, 0)
            say(a.prefs.recipelogSite.removePrefix("https://"), Ui.TEXT3, 15f, 2)
            val n = a.app.recipes.index.entries.count { it.id.startsWith(app.toque.core.recipelog.RlRecipes.ID_PREFIX) }
            val etat = tr("Recettes sur le robot : %d", n) + if (link.syncing) " · " + tr("Synchronisation…") else ""
            if (link.syncing && !a.snapshot.busy) box.addView(attente(LogoView(c, boucle = true), Ui.text(c, etat, 16f, Ui.TEXT)), Ui.lp(t = 14))
            else say(etat, Ui.TEXT, 16f, 14)
            if (link.problem.isNotEmpty()) say(link.problem, Ui.WARN)
            val rights = a.prefs.recipelogRights
            fun right(key: String, label: String) = say((if (key in rights) "✓  " else "—  ") + label, if (key in rights) Ui.TEXT2 else Ui.TEXT3, 15.5f, 6)
            box.addView(Ui.label(c, tr("Droits de ce robot"), Ui.TEXT2, 12f), Ui.lp(t = 18, b = 2))
            right("lire", tr("Lire les recettes du dossier CookLog"))
            right("ecrire", tr("Créer et modifier des recettes"))
            right("etat", tr("Envoyer l'état du robot"))
            right("piloter", tr("Ouvrir une recette sur le robot depuis RecipeLog"))
            say(tr("Ces droits se règlent dans RecipeLog. Rien ne peut démarrer le moteur ni la chauffe à distance."), Ui.TEXT3, 14.5f)
            val row = Ui.horizontal(c)
            row.addView(Ui.button(c, tr("Synchroniser"), Ui.Style.PRIMARY, Icon.Kind.SYNC, height = 56) { link.syncNow() }, Ui.lp(Ui.WRAP, Ui.WRAP, r = 12))
            row.addView(Ui.button(c, tr("Couper la liaison"), Ui.Style.GHOST, height = 56) {
                a.confirm(tr("Couper la liaison ?"), tr("Le robot oublie sa clé. Les recettes déjà reçues restent sur le robot. Pensez aussi à couper ce robot dans RecipeLog."),
                    tr("Couper la liaison"), danger = true) { link.unlink() }
            })
            box.addView(row, Ui.lp(t = 18))
            return
        }
        if (pairing != null) say(pairing.message, Ui.WARN)
        else if (link.cut) say(link.problem, Ui.WARN)
        val address = field(typedSite ?: pairing?.site?.name ?: a.prefs.recipelogSite.removePrefix("https://"), tr("Adresse du site (ex. nom.recipelog.cc)")).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, st: Int, c1: Int, a1: Int) {}
                override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c1: Int) {}
                override fun afterTextChanged(s: android.text.Editable?) { typedSite = s?.toString() }
            })
        }
        box.addView(address, Ui.lp(Ui.MATCH, Ui.u(58), t = 14))
        box.addView(Ui.button(c, tr("Relier"), Ui.Style.PRIMARY, Icon.Kind.LINK, height = 56) { connectRecipeLog(address.text.toString()) }, Ui.lp(Ui.WRAP, Ui.WRAP, t = 14))
    }

    private fun connectRecipeLog(text: String) {
        val link = a.app.recipeLog
        val site = app.toque.core.recipelog.RlSite.parse(text)
        if (site == null) {
            a.toast(tr("Adresse incorrecte. Exemple : nom.recipelog.cc (en HTTPS)."), Ui.WARN)
            return
        }
        a.hideKeyboard()
        fun go() {
            typedSite = null
            val version = try { a.packageManager.getPackageInfo(a.packageName, 0).versionName ?: "" } catch (_: Exception) { "" }
            link.pair(site, a.prefs.activeRobot.label, version)
        }
        val other = link.store.site
        if (other.isNotEmpty() && other != site.origin && (link.store.ids().isNotEmpty() || link.store.drafts().isNotEmpty()))
            a.confirm(tr("Changer de site ?"), tr("Les recettes et les brouillons de %s gardés sur le robot seront effacés. Ils restent dans RecipeLog, sauf les brouillons pas encore envoyés.",
                other.removePrefix("https://")), tr("Changer de site"), danger = true) { go() }
        else go()
    }

    private fun renderMenu() {
        menu.removeAllViews()
        for ((i, p) in pages.withIndex()) {
            val on = i == page
            val row = Ui.horizontal(c)
            row.setPadding(Ui.u(14), 0, Ui.u(12), 0)
            row.minimumHeight = Ui.u(50)
            row.background = if (on) Ui.round(Ui.SURFACE, Ui.R_BOUTON) else Ui.pressable(Ui.round(0, Ui.R_BOUTON), Ui.R_BOUTON)
            if (on) Ui.lift(row, 1.5f)
            row.addView(Icon(c, p.icon, if (on) Ui.ACCENT else Ui.TEXT2), LinearLayout.LayoutParams(Ui.u(20), Ui.u(20)).apply { rightMargin = Ui.u(11) })
            row.addView(Ui.ellipsize(Ui.text(c, p.title, 16f, if (on) Ui.TEXT else Ui.TEXT2, if (on) Ui.MEDIUM else Ui.REGULAR)), LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
            row.isClickable = true
            row.tap { page = i; renderMenu() }
            menu.addView(row, Ui.lp(b = 4))
        }
        pageBox.removeAllViews()
        val content = pages[page].content
        (content.parent as? android.view.ViewGroup)?.removeView(content)
        pageBox.addView(Ui.scroll(c, content), Ui.flp())
    }

    private fun field(value: String, hint: String) = Form.field(c, value, hint)

    private fun toggle(label: String, initial: Boolean, onChange: (Boolean) -> Unit): LinearLayout = Form.toggle(c, label, initial, onChange)

    private fun soundsInfo(count: Int): String {
        val dir = "Android/data/${c.packageName}/files/sons/"
        val base = tr("Pour mettre vos propres sons, déposez dans %s des fichiers .wav, .ogg ou .mp3 nommés demarrage, debut, fin, recette, alerte, pause, appui, pesee, trop ou compte, puis rechargez.").format(dir)
        val mine = if (count == 0) base else base + " " + tr("Sons personnels : %d").format(count)
        if (app.toque.Sounds.Kind.COUNTDOWN !in a.sounds.custom) return mine
        val ms = a.sounds.lengthMs(app.toque.Sounds.Kind.COUNTDOWN)
        return mine + " " + if (ms == null) tr("Compte à rebours : fichier illisible, ignoré.")
        else tr("Compte à rebours : il part à %s s de la fin.").format(String.format("%.1f", ms / 1000.0))
    }

    /** Volume des médias du robot, celui des sons de l'appli. */
    private fun volumeRow(): LinearLayout {
        val row = Ui.horizontal(c)
        row.addView(Ui.text(c, tr("Volume"), 17f, Ui.TEXT), LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
        val value = Ui.text(c, "", 17f, Ui.TEXT, Ui.MEDIUM).apply { gravity = Gravity.CENTER }
        fun paint() {
            value.text = "${a.sounds.volume} / ${a.sounds.maxVolume}"
        }
        paint()
        row.addView(Ui.button(c, "", icon = Icon.Kind.MINUS, height = 44) {
            a.sounds.volume = a.sounds.volume - 1; paint(); a.sound(app.toque.Sounds.Kind.START)
        })
        row.addView(value, LinearLayout.LayoutParams(Ui.u(80), Ui.WRAP))
        row.addView(Ui.button(c, "", icon = Icon.Kind.PLUS, height = 44) {
            a.sounds.volume = a.sounds.volume + 1; paint(); a.sound(app.toque.Sounds.Kind.START)
        })
        row.addView(Ui.button(c, tr("Écouter"), height = 44, textSize = 16f) {
            a.sound(app.toque.Sounds.Kind.END)
        }, Ui.lp(Ui.WRAP, Ui.WRAP, l = 12))
        return row
    }

    private fun link(label: String, onClick: () -> Unit): LinearLayout {
        val row = Ui.horizontal(c)
        row.setPadding(Ui.u(4), Ui.u(14), Ui.u(4), Ui.u(14))
        row.addView(Ui.text(c, label, 17f, Ui.TEXT), LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
        row.addView(Icon(c, Icon.Kind.CHEVRON, Ui.TEXT3), LinearLayout.LayoutParams(Ui.u(20), Ui.u(20)))
        row.background = Ui.pressable(Ui.round(0, 8f), 8f)
        row.isClickable = true
        row.tap { onClick() }
        return row
    }

    /** Menu déroulant : la valeur choisie, et la liste qui s'ouvre en dessous. */
    private fun dropdown(options: List<Pair<String, String>>, selected: String, onPick: (String) -> Unit): View {
        val box = Ui.horizontal(c)
        box.setPadding(Ui.u(16), 0, Ui.u(14), 0)
        box.background = Ui.pressable(Ui.round(Ui.SURFACE2, Ui.R_BOUTON, Ui.STROKE, 1f), Ui.R_BOUTON)
        val label = options.firstOrNull { it.first == selected }?.second ?: options.first().second
        box.addView(Ui.text(c, label, 19f, Ui.TEXT), LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
        box.addView(Icon(c, Icon.Kind.CHEVRON, Ui.TEXT2).apply { rotation = 90f }, LinearLayout.LayoutParams(Ui.u(22), Ui.u(22)))
        box.isClickable = true
        box.tap {
            val list = Ui.vertical(c)
            list.setPadding(0, Ui.u(6), 0, Ui.u(6))
            val scroll = ScrollView(c).apply {
                addView(list)
                background = Ui.round(Ui.SURFACE3, Ui.R_BOUTON, Ui.STROKE, 1f)
            }
            val height = if (options.size > 7) Ui.u(400) else ViewGroup.LayoutParams.WRAP_CONTENT
            val popup = PopupWindow(scroll, box.width, height, false)
            for ((code, name) in options) {
                val row = Ui.text(c, name, 19f, if (code == selected) Ui.ACCENT else Ui.TEXT)
                row.setPadding(Ui.u(16), Ui.u(14), Ui.u(16), Ui.u(14))
                row.background = Ui.pressable(Ui.round(0, 0f), 0f)
                row.isClickable = true
                row.tap {
                    popup.dismiss()
                    if (code != selected) onPick(code)
                }
                list.addView(row, Ui.lp(Ui.MATCH, Ui.WRAP))
            }
            popup.setBackgroundDrawable(ColorDrawable(0))
            popup.isOutsideTouchable = true
            popup.elevation = Ui.uf(8f)
            popup.showAsDropDown(box, 0, Ui.u(6))
        }
        return box
    }

    private fun renderModes() {
        modeRow.removeAllViews()
        for (m in Prefs.Mode.values()) {
            modeRow.addView(Ui.toggleChip(c, when (m) {
                Prefs.Mode.DEMO -> tr("Démo")
                Prefs.Mode.TWIN -> tr("Jumeau (PC)")
                Prefs.Mode.HARDWARE -> tr("Machine réelle")
            }, mode == m) { mode = m; renderModes() }, Ui.lp(Ui.WRAP, Ui.WRAP, r = 8))
        }
        twinBox.visibility = if (mode == Prefs.Mode.TWIN) View.VISIBLE else View.GONE
        serialBox.visibility = if (mode == Prefs.Mode.HARDWARE) View.VISIBLE else View.GONE
        linkText.text = when (mode) {
            Prefs.Mode.DEMO -> tr("Base moteur simulée : pour essayer l'appli sur n'importe quel appareil Android.")
            Prefs.Mode.TWIN -> tr("Jumeau numérique du SDK lancé sur un PC (tools/twin.py). Avec « adb reverse tcp:8765 tcp:8765 », gardez 127.0.0.1.")
            Prefs.Mode.HARDWARE -> tr("Pilote le vrai moteur par le port série. Exige le root. L'appli d'origine est coupée du moteur (réversible).")
        } + if (mode == Prefs.Mode.TWIN) "" else "\n" + tr("Robot : %s", a.prefs.robotModel.label) + " (" + a.prefs.serialDevice + ")"
    }

    private fun applyMode() {
        if (a.snapshot.busy) {
            a.toast(tr("Arrêtez d'abord le programme en cours"), Ui.WARN)
            return
        }
        if (mode == Prefs.Mode.HARDWARE && a.prefs.mode != Prefs.Mode.HARDWARE) {
            a.confirm(
                tr("Piloter la vraie machine"),
                tr("CookLog va prendre le contrôle du moteur et de la chauffe à la place de l'appli d'origine.\n\n" +
                    "Premier essai : bol vide, couvercle fermé, à portée de l'interrupteur principal. " +
                    "Si quoi que ce soit semble anormal, coupez l'interrupteur."),
                tr("Continuer"), danger = true,
            ) { prepareHardware() }
            return
        }
        save()
    }

    private fun save() {
        a.prefs.mode = mode
        val customDev = serialDeviceField.text.toString().trim()
        if (customDev.isNotEmpty()) a.prefs.serialDevice = customDev
        TemperatureTable.current = a.prefs.activeRobot.temperatures
        a.prefs.bootLaunch = true
        a.prefs.twinHost = host.text.toString().trim().ifEmpty { "127.0.0.1" }
        a.prefs.twinPort = port.text.toString().trim().toIntOrNull() ?: 8765
        a.machine.reconfigure { v -> if (v.ok) a.toast(tr("Mode : %s", mode.label), Ui.OK) else a.refusal(v) }
        a.refreshTitle()
    }

    private fun prepareHardware() {
        a.toast(tr("Vérifications…"))
        Thread {
            val problems = ArrayList<String>()
            if (!RootShell.available()) problems += tr("accès root refusé")
            val sync = LidlSync(a, a.prefs, a.app.recipes, a.app.log)
            if (problems.isEmpty() && sync.installed()) {
                if (sync.components().hardwareService != null && !sync.setVendorHardware(false))
                    problems += tr("impossible de couper l'appli d'origine du moteur")
                sync.forceStop()
            }
            view.post {
                if (problems.isNotEmpty()) {
                    a.confirm(tr("Machine réelle indisponible"), problems.joinToString("\n") { "• $it" }, "OK", tr("Fermer")) {}
                } else save()
            }
        }.start()
    }

    private fun restoreVendor() {
        a.confirm(
            tr("Revenir à l'appli d'origine"),
            tr("CookLog libère le moteur, rend l'accès à l'appli Monsieur Cuisine d'origine et passe en mode Démo. " +
                "CookLog ne s'ouvrira plus au démarrage du robot."),
            tr("Revenir"),
        ) {
            a.prefs.mode = Prefs.Mode.DEMO
            a.prefs.bootLaunch = false
            KnobLight.release()
            a.machine.reconfigure {
                Thread {
                    val sync = LidlSync(a, a.prefs, a.app.recipes, a.app.log)
                    sync.setVendorHardware(true)
                    val launch = sync.components().launch
                    view.post {
                        if (launch != null) a.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        else a.toast(tr("Appli d'origine introuvable"), Ui.WARN)
                    }
                }.start()
            }
        }
    }

    private fun sync(online: Boolean) {
        if (syncing) return
        if (!online && a.prefs.mode != Prefs.Mode.HARDWARE) {
            a.toast(tr("Disponible une fois CookLog installé sur le robot (mode Machine réelle)"), Ui.WARN)
            return
        }
        syncing = true
        refreshLogos()
        syncText.text = tr("Synchronisation en cours… (quelques minutes)")
        Thread {
            val r = if (online) OnlineSync(a, a.prefs, a.app.recipes, a.app.log).sync { msg -> view.post { syncText.text = msg } }
            else LidlSync(a, a.prefs, a.app.recipes, a.app.log).importNow { msg -> view.post { syncText.text = msg } }
            view.post {
                syncing = false
                refreshLogos()
                refreshSync()
                a.toast(r.message, if (r.ok) Ui.OK else Ui.WARN)
            }
        }.start()
    }

    private fun refreshTime(message: String? = null) {
        val zone = TimeSync.current()
        val mode = if (a.prefs.timeZone == ZoneLookup.AUTO) tr("automatique") else tr("choisi à la main")
        timeText.text = tr("Il est %s · fuseau %s (%s)", TimeSync.clock(), zone.replace('_', ' '), mode) +
            (message?.let { "\n" + it } ?: "")
    }

    private fun setClock() {
        if (settingTime) return
        settingTime = true
        timeText.text = tr("Réglage de l'heure…")
        Thread {
            val r = try {
                TimeSync(a, a.prefs, a.app.log).run()
            } catch (e: Exception) {
                TimeSync.Result(false, TimeSync.current(), e.message ?: e.toString())
            }
            a.runOnUiThread {
                settingTime = false
                refreshTime(if (r.ok) null else r.message)
                if (r.ok) a.toast(r.message, Ui.OK)
            }
        }.start()
    }

    private fun refreshSync() {
        val last = a.prefs.lastSyncResult
        syncText.text = (if (last.isEmpty()) tr("Jamais synchronisé") else tr("Dernière synchro le %s", last)) +
            "\n" + tr("%d recettes dans CookLog", a.app.recipes.count)
    }

    // ------------------------------------------------------------------ mises à jour

    /** Nom affiché d'une version : son numéro, ou « 1.4.2 bêta (6eb3b1d) » pour une bêta. */
    private fun label(r: Release?): String =
        if (r == null) "" else if (r.beta) tr("%s bêta (%s)", r.version, r.commit.take(7)) else r.version

    private fun renderUpdate() {
        val r = release
        val installed = tr("Version installée : %s", updater.installedVersion)
        updText.setTextColor(if (upd == Upd.ERROR) Ui.WARN else if (upd == Upd.AVAILABLE) Ui.TEXT else Ui.TEXT2)
        updText.text = when (upd) {
            Upd.IDLE -> installed + "\n" + tr("Les nouvelles versions sont publiées sur GitHub.")
            Upd.CHECKING -> installed + "\n" + tr("Recherche sur GitHub…")
            Upd.UP_TO_DATE -> installed + "\n" + tr("CookLog est à jour.")
            Upd.AVAILABLE -> installed + "\n" + tr("Nouvelle version disponible : %s", label(r)) + notes(r)
            Upd.DOWNLOADING -> tr("Téléchargement de la version %s… %d %%", label(r), updPercent)
            Upd.INSTALLING -> tr("Installation de la version %s… Le robot va redémarrer tout seul, puis CookLog se rouvre.", label(r))
            Upd.ERROR -> installed + "\n" + updMessage
        }
        refreshLogos()
        updButtons.removeAllViews()
        when (upd) {
            Upd.IDLE, Upd.UP_TO_DATE, Upd.ERROR ->
                updButtons.addView(Ui.button(c, tr("Rechercher une mise à jour"), Ui.Style.PRIMARY, Icon.Kind.SYNC, height = 58) { checkUpdate() })
            Upd.AVAILABLE -> {
                updButtons.addView(Ui.button(c, tr("Installer la version %s", label(r)), Ui.Style.PRIMARY, Icon.Kind.CHECK, height = 58) { installUpdate() },
                    Ui.lp(Ui.WRAP, Ui.WRAP, r = 10))
                updButtons.addView(Ui.button(c, tr("Plus tard"), Ui.Style.GHOST, height = 58) { upd = Upd.IDLE; renderUpdate() })
            }
            else -> {}
        }
    }

    /**
     * Résumé des nouveautés d'une version, tiré de ses notes (écrites depuis CHANGELOG.md) : la partie
     * française, ou la partie anglaise (après 🇬🇧) si l'appli n'est pas en français.
     */
    private fun notes(r: Release?): String {
        val all = r?.notes?.lines() ?: return ""
        val start = all.indexOfFirst { it.startsWith("## Nouveaut") }.let { if (it < 0) 0 else it + 1 }
        val section = all.drop(start).takeWhile { !it.startsWith("## ") }
        val flag = section.indexOfFirst { it.trim().startsWith("🇬🇧") }
        val french = I18n.current.code == "fr"
        val part = when {
            flag < 0 -> section
            french -> section.take(flag)
            else -> section.drop(flag + 1)
        }
        val text = part.map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith(">") }
            .joinToString("\n") { it.replace(Regex("^#+ *"), "").replace("**", "").replace("`", "").replace(Regex("^\\* "), "• ").replace("*", "") }
            .replace(Regex("\n(?!• )"), " ")
            .lines().take(5).joinToString("\n")
        if (text.isEmpty()) return ""
        return "\n\n" + if (text.length > 420) text.substring(0, 420) + "…" else text
    }

    private fun checkUpdate() {
        if (upd == Upd.CHECKING || upd == Upd.DOWNLOADING || upd == Upd.INSTALLING) return
        upd = Upd.CHECKING
        renderUpdate()
        Thread {
            try {
                val r = updater.check(a.prefs.betaUpdates)
                view.post {
                    release = r
                    upd = if (r != null) Upd.AVAILABLE else Upd.UP_TO_DATE
                    renderUpdate()
                    if (upd == Upd.AVAILABLE) installUpdate()
                }
            } catch (e: Updater.Failure) {
                view.post { upd = Upd.ERROR; updMessage = e.message ?: tr("Erreur"); renderUpdate() }
            } catch (e: Exception) {
                a.app.log.crash("maj", e)
                view.post { upd = Upd.ERROR; updMessage = tr("Erreur inattendue : %s", e.message); renderUpdate() }
            }
        }.start()
    }

    /** Propose l'installation dans une fenêtre (toujours visible, même si la carte est hors écran). */
    private fun installUpdate() {
        val r = release ?: return
        if (a.snapshot.busy) {
            a.toast(tr("Arrêtez d'abord le programme en cours"), Ui.WARN)
            return
        }
        a.confirm(
            tr("Version %s disponible", label(r)),
            notes(r).trim().let { if (it.isEmpty()) "" else it + "\n\n" } +
                tr("CookLog va la télécharger depuis GitHub, l'installer puis redémarrer le robot (une à deux minutes). " +
                    "Le moteur reste arrêté pendant l'opération."),
            tr("Installer"), tr("Plus tard"), icon = Icon.Kind.SYNC,
        ) {
            a.machine.suspendPort { v ->
                if (!v.ok) { a.refusal(v); return@suspendPort }
                upd = Upd.DOWNLOADING
                updPercent = 0
                renderUpdate()
                Thread {
                    try {
                        val file = updater.download(r) { p -> view.post { updPercent = p; renderUpdate() } }
                        view.post { upd = Upd.INSTALLING; renderUpdate() }
                        updater.install(file)
                    } catch (e: Updater.Failure) {
                        view.post { updateFailed(e.message ?: tr("Erreur")) }
                    } catch (e: Exception) {
                        a.app.log.crash("maj", e)
                        view.post { updateFailed(tr("Erreur inattendue : %s", e.message)) }
                    }
                }.start()
            }
        }
    }

    private fun updateFailed(message: String) {
        a.machine.resumePort()
        upd = Upd.ERROR
        updMessage = message
        renderUpdate()
        a.toast(message, Ui.WARN)
    }

    override fun onShow() {
        mode = a.prefs.mode
        renderModes()
        if (!syncing) refreshSync()
        paintRecipeLog()
        unsubLink = a.app.recipeLog.onChange { paintRecipeLog() }
    }

    override fun onHide() {
        unsubLink?.invoke()
        unsubLink = null
    }

    override fun onSnapshot(s: Snapshot) {
        refreshLogos()
        bowlText.text = if (s.hasSample) tr("Capteur du bol en ce moment : %s. Vérifiez qu'il change quand vous retirez le bol avant d'activer cette option.",
            if (s.bowlDetected) tr("bol détecté") else tr("bol NON détecté")) else tr("Base non connectée")
    }
}
