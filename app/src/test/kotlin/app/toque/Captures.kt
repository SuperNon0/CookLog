package app.toque

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import app.toque.core.machine.LinkState
import app.toque.core.machine.Snapshot
import app.toque.core.recipes.Ingredient
import app.toque.core.recipes.IngredientGroup
import app.toque.core.recipes.Recipe
import app.toque.core.recipes.Step
import app.toque.core.recipes.StepMachine
import app.toque.core.recipes.Weigh
import app.toque.ui.MainActivity
import app.toque.ui.Screen
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

/**
 * Captures d'écran de l'interface, à l'échelle de l'écran du Monsieur Cuisine Smart (1280 × 800),
 * sans robot ni émulateur. Les images vont dans app/build/captures.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [28], qualifiers = "w1280dp-h800dp-land-mdpi")
abstract class Captures {
    protected val dir = File(System.getProperty("captures.dir") ?: "build/captures").apply { mkdirs() }

    protected fun activity(setup: (Prefs) -> Unit = {}): MainActivity {
        val application = androidx_free_app()
        // Pas de service machine : l'interface reçoit ses états par MachineClient.preview().
        val sink = android.os.Messenger(android.os.Handler(android.os.Looper.getMainLooper()) { true })
        org.robolectric.Shadows.shadowOf(application).setComponentNameAndServiceForBindService(
            android.content.ComponentName(app.toque.machine.Ipc.PILOT_PACKAGE, app.toque.machine.Ipc.PILOT_SERVICE), sink.binder)
        setup(application.prefs)
        app.toque.core.machine.TemperatureTable.current = application.prefs.activeRobot.temperatures
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        // Laisser passer l'animation d'ouverture.
        for (i in 0 until 40) idle(100)
        return a
    }

    private fun androidx_free_app(): ToqueApp =
        org.robolectric.RuntimeEnvironment.getApplication() as ToqueApp

    protected fun idle(ms: Long = 50) {
        ShadowLooper.idleMainLooper(ms, TimeUnit.MILLISECONDS)
        Thread.sleep(30)
        ShadowLooper.idleMainLooper()
    }

    protected fun shot(a: MainActivity, name: String, frames: Int = 40, logo: (() -> View)? = null) {
        idle(400)
        logo?.invoke()?.visibility = View.VISIBLE
        val root: View = a.window.decorView.rootView
        val w = 1280
        val h = 800
        root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, w, h)
        idle(16)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        // Quelques images de suite : les animations (jauge) avancent comme sur le robot.
        for (i in 0 until frames) {
            root.draw(Canvas(bmp))
            ShadowLooper.idleMainLooper(16, TimeUnit.MILLISECONDS)
        }
        // Robolectric coupe les animations sans fin après deux tours : vérifier que la boucle est lancée,
        // puis dessiner l'instant où le logo est entier.
        if (logo != null) {
            val v = premierLogo(logo())!!
            fun champ(nom: String) = v.javaClass.getDeclaredField(nom).apply { isAccessible = true }
            org.junit.Assert.assertNotNull("le logo s'anime", champ("anim").get(v))
            champ("t").setFloat(v, 0.735f)
        }
        root.draw(Canvas(bmp))
        FileOutputStream(File(dir, "$name.png")).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun premierLogo(v: View): app.toque.ui.LogoView? = v as? app.toque.ui.LogoView
        ?: (v as? android.view.ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { premierLogo(g.getChildAt(it)) } }

    protected fun champCarrousel(p: app.toque.ui.screens.ProgramsScreen) =
        p.javaClass.getDeclaredField("carrousel").apply { isAccessible = true }.get(p) as app.toque.ui.Carrousel

    /** Une seule image, sans avancer le temps : pour voir un mouvement en cours. */
    protected fun photo(a: MainActivity, name: String) {
        val bmp = Bitmap.createBitmap(1280, 800, Bitmap.Config.ARGB_8888)
        a.window.decorView.rootView.draw(Canvas(bmp))
        FileOutputStream(File(dir, "$name.png")).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    protected fun ready(weight: Int = 0, temp: Int = 0) = Snapshot(
        link = LinkState.READY, transportName = "Démo", transportUp = true, hasSample = true,
        weightG = weight, scaleStable = true, actualTempC = temp, bowlDetected = true, firmware = 3090,
    )

    protected fun samples(a: MainActivity) {
        val repo = a.app.recipes
        repo.replaceAll(SAMPLES)
        // Attendre l'écriture et la reconstruction de l'index (fil des recettes).
        for (i in 0 until 100) {
            idle(20)
            if (repo.loaded && repo.count == SAMPLES.size) break
            Thread.sleep(20)
        }
        repo.setFavorite("s4", true)
        repo.setFavorite("s2", true)
        repo.setFavorite("s5", true)
        repo.setFavorite("s3", true)
        idle(200)
        Thread.sleep(200)
        idle(200)
    }

    protected fun push(a: MainActivity, s: Screen) {
        a.push(s)
        idle()
    }

    companion object {
        val RISOTTO = Recipe(
            id = "s1", title = "Risotto aux champignons", category = "Plat", servings = 4, totalMinutes = 35, difficulty = 2,
            ingredients = listOf(IngredientGroup(items = listOf(
                Ingredient("1", "", "oignon"), Ingredient("30", "g", "huile d'olive"), Ingredient("300", "g", "riz arborio"),
                Ingredient("10", "cl", "vin blanc"), Ingredient("80", "cl", "bouillon de légumes"), Ingredient("250", "g", "champignons de Paris"),
                Ingredient("50", "g", "parmesan"),
            ))),
            steps = listOf(
                Step("Mettez l'oignon coupé en deux dans le bol et hachez.", StepMachine(seconds = 5, speed = 5)),
                Step("Raclez les parois, ajoutez 30 g d'huile d'olive et faites revenir.", StepMachine(seconds = 180, speed = 1, tempC = 100)),
                Step("Pesez le riz arborio.", weigh = Weigh("riz arborio", 300)),
                Step("Ajoutez le riz et faites le nacrer en sens inverse, sans le gobelet, jusqu'à ce que les grains deviennent translucides.",
                    StepMachine(seconds = 180, speed = 1, tempC = 100, reverse = true)),
                Step("Versez 10 cl de vin blanc et 80 cl de bouillon de légumes.", null),
                Step("Faites cuire.", StepMachine(seconds = 1080, speed = 1, tempC = 100, reverse = true)),
                Step("Ajoutez le parmesan, mélangez et servez."),
            ),
        )
        val SAMPLES = listOf(
            RISOTTO,
            Recipe("s2", "Velouté de potimarron", "Soupe", totalMinutes = 40),
            Recipe("s3", "Pain de mie maison", "Boulangerie", totalMinutes = 130),
            Recipe("s4", "Poulet au curry et lait de coco", "Plat", totalMinutes = 45, rating = 4.6, ratingCount = 212),
            Recipe("s5", "Gâteau fondant au chocolat", "Dessert", totalMinutes = 50, rating = 4.8, ratingCount = 431),
            Recipe("s6", "Pâte à pizza", "Boulangerie", totalMinutes = 80),
            Recipe("s7", "Soupe à l'oignon gratinée", "Soupe", totalMinutes = 55),
            Recipe("s8", "Blanquette de veau", "Plat", totalMinutes = 105),
            Recipe("s9", "Houmous maison", "Apéritif", totalMinutes = 10),
            Recipe("s10", "Crème pâtissière", "Dessert", totalMinutes = 15),
            Recipe("s11", "Dahl de lentilles corail", "Plat", totalMinutes = 30),
            Recipe("s12", "Brioche tressée", "Boulangerie", totalMinutes = 180),
        )
    }
}

/** Mon frigo : accueil, rayons et recettes possibles. */
class CapturesFrigo : Captures() {
    private fun dish(id: String, title: String, minutes: Int, vararg names: String) = Recipe(id, title, "Plat", totalMinutes = minutes, servings = 4,
        ingredients = listOf(IngredientGroup(items = names.map { Ingredient(name = it) })), steps = listOf(Step("Servez.")))

    private fun tour(theme: String) {
        val a = activity { p ->
            p.theme = theme
            p.language = "fr"
            app.toque.core.i18n.I18n.select("fr")
            p.robot = "smart"
            p.fridge = true
            p.guidedRecipe = ""
        }
        samples(a)
        a.app.recipes.upsertAll(listOf(
            dish("f1", "Riz sauté aux œufs", 20, "riz", "œufs", "oignon"), dish("f2", "Riz à la mexicaine", 30, "riz", "oignon", "coulis de tomate", "petits pois"),
            dish("f3", "Mafé de poulet", 45, "poulet", "oignons", "carottes", "patate douce"), dish("f4", "Purée de carottes", 25, "carottes", "beurre"),
            dish("f5", "Gratin de pommes de terre", 60, "pommes de terre", "ail", "crème", "beurre"),
        ))
        a.app.machine.preview(ready())
        a.app.fridge.clear()
        shot(a, "$theme-20-accueil-frigo-vide")
        a.app.fridge.add(listOf("Oignon", "Ail", "Œuf", "Riz", "Carotte", "Beurre"))
        for (i in 0 until 100) { idle(20); if (!a.app.fridge.busy) break }
        org.junit.Assert.assertEquals(setOf("f1", "f4"), a.app.fridge.found.filter { it.missing.isEmpty() }.map { it.entry.id }.toSet())
        shot(a, "$theme-21-accueil-frigo")
        // Les favoris restent à un appui de l'accueil.
        a.app.fridge.homeFavorites = true
        a.app.recipes.setFavorite("s4", true) // redessine l'accueil
        idle(200)
        shot(a, "$theme-24-accueil-favoris")
        a.app.fridge.homeFavorites = false
        push(a, app.toque.ui.screens.FridgeScreen(a))
        shot(a, "$theme-22-mon-frigo")
        push(a, app.toque.ui.screens.FridgeResultsScreen(a))
        shot(a, "$theme-23-avec-ce-que-jai")
    }

    @Test
    fun clair() = tour("light")

    @Test
    fun sombre() = tour("dark")
}

/** Multiplicateur, minuteur et nouvelles étapes d'une recette guidée. */
class CapturesRecetteGuidee : Captures() {
    private val rice = Recipe(
        id = "g1", title = "Riz au lait de coco", category = "Dessert", servings = 4, totalMinutes = 60,
        ingredients = listOf(IngredientGroup(items = listOf(
            Ingredient("2,6", "kg", "riz rond"), Ingredient("80", "cl", "lait de coco"), Ingredient("2", "", "citrons verts")))),
        steps = listOf(
            Step("Pesez le riz.", weigh = Weigh("riz rond", 2600)),
            Step("Faites cuire le riz.", StepMachine(app.toque.core.recipes.StepProgram.RICE, 1800, tempC = 100)),
            Step("Laissez reposer sous un torchon.", timer = app.toque.core.recipes.StepTimer(900)),
            Step("Réchauffez à la vapeur.", StepMachine(app.toque.core.recipes.StepProgram.STEAM, 600, preheat = true)),
            Step("Servez avec 80 cl de lait de coco."),
        ),
    )

    @Test
    fun tour() {
        val a = activity { p ->
            p.theme = "light"
            p.language = "fr"
            app.toque.core.i18n.I18n.select("fr")
            p.robot = "smart"
            p.guidedRecipe = ""
        }
        samples(a)
        a.app.machine.preview(ready())
        a.open(app.toque.ui.Section.RECIPES)
        val sheet = app.toque.ui.screens.RecipeScreen(a, rice)
        push(a, sheet)
        fun call(o: Any, name: String, vararg args: Any) = o.javaClass.declaredMethods.first { it.name == name && it.parameterCount == args.size }
            .apply { isAccessible = true }.invoke(o, *args)
        shot(a, "guide-1-fiche")
        call(sheet, "setFactor", 2.0)
        shot(a, "guide-2-fiche-x2")
        call(sheet, "chooseMass", app.toque.core.recipes.Scaling.totalGrams(rice))
        shot(a, "guide-3-masse")
        a.closeOverlay()

        val cook = app.toque.ui.screens.CookScreen(a, rice, 0, 2.0)
        push(a, cook)
        shot(a, "guide-4-pesee-trop-lourde")
        call(cook, "go", 1)
        shot(a, "guide-5-riz")
        call(cook, "go", 2)
        shot(a, "guide-6-minuteur")
        org.junit.Assert.assertTrue(cook.onKnobPress())
        shot(a, "guide-7-minuteur-en-cours")
        val t = a.timers.find("g1", 2)!!
        org.junit.Assert.assertTrue(t.isFor("g1", 2))
        org.junit.Assert.assertEquals(2.0, a.prefs.guidedFactor, 1e-6)
        call(cook, "go", 3)
        org.junit.Assert.assertTrue(cook.subtitle, cook.subtitle.contains("Minuteur"))
        shot(a, "guide-8-vapeur-minuteur-ailleurs")
        // Fin du minuteur : il sonne, le robot n'a rien reçu.
        idle(15 * 60_000L)
        org.junit.Assert.assertEquals(app.toque.core.recipes.KitchenTimer.State.RINGING, t.state)
        shot(a, "guide-9-sonnerie")
        org.junit.Assert.assertFalse(a.snapshot.busy)
        a.stopTimer(t)
        org.junit.Assert.assertFalse(t.active)
        call(cook, "go", 4)
        shot(a, "guide-10-quantites")
    }
}

class CapturesInterface : Captures() {
    private fun tour(theme: String) {
        val a = activity { p ->
            p.theme = theme
            p.language = "fr"
            app.toque.core.i18n.I18n.select("fr")
            p.robot = "smart"
            p.guidedRecipe = "s1"
            p.guidedStep = 3
        }
        samples(a)
        val b = a
        b.app.machine.preview(ready())
        shot(b, "$theme-1-accueil")

        b.open(app.toque.ui.Section.RECIPES)
        shot(b, "$theme-2-recettes")
        push(b, app.toque.ui.screens.RecipeScreen(b, RISOTTO))
        shot(b, "$theme-3-fiche")

        b.open(app.toque.ui.Section.MANUAL)
        shot(b, "$theme-4-manuel")
        b.app.machine.preview(ready(weight = 842, temp = 70).copy(
            jobActive = true, jobKind = "MANUAL", jobLabel = "Cuisson manuelle", jobState = "RUNNING",
            remainingMs = 192_000, totalMs = 300_000, elapsedMs = 108_000, jobSpeed = 2, jobTempLevel = 11, speedLevel = 2,
        ))
        shot(b, "$theme-5-cuisson")
        b.app.machine.preview(ready())
        idle()

        // Pas à pas : la pesée du riz (étape 3), en train de couler
        b.open(app.toque.ui.Section.RECIPES)
        val cook = app.toque.ui.screens.CookScreen(b, RISOTTO, 2)
        push(b, cook)
        for (g in intArrayOf(40, 90, 140, 180, 212)) {
            b.app.machine.preview(ready(weight = g))
            idle(200)
        }
        shot(b, "$theme-6-pesee", frames = 8)
        for (g in intArrayOf(260, 300)) {
            b.app.machine.preview(ready(weight = g))
            idle(200)
        }
        shot(b, "$theme-7-pesee-ok", frames = 150)
        b.app.machine.preview(ready(weight = 372))
        shot(b, "$theme-8-pesee-trop", frames = 150)

        // Étape avec quantités dans le texte, puis la fenêtre de pesée
        b.app.machine.preview(ready(weight = 372))
        val go = cook.javaClass.getDeclaredMethod("go", Int::class.javaPrimitiveType).apply { isAccessible = true }
        go.invoke(cook, 4)
        idle()
        shot(b, "$theme-9-etape-quantites")
        val found = app.toque.core.recipes.Quantities.find(RISOTTO.steps[4].text, RISOTTO.allIngredients)
        val open = cook.javaClass.getDeclaredMethod("openWeigh", List::class.java, Int::class.javaPrimitiveType).apply { isAccessible = true }
        open.invoke(cook, found, 0)
        idle()
        for (g in intArrayOf(400, 430, 450)) {
            b.app.machine.preview(ready(weight = g))
            idle(200)
        }
        shot(b, "$theme-10-fenetre-pesee", frames = 10)
        b.closeOverlay()
        go.invoke(cook, 3)
        idle()
        shot(b, "$theme-11-etape-machine")

        b.open(app.toque.ui.Section.PROGRAMS)
        b.app.machine.preview(ready(weight = 320))
        val page = b.current as app.toque.ui.screens.ProgramsScreen
        val rond = champCarrousel(page)
        org.junit.Assert.assertEquals(12, page.progs.size)
        fun cran(n: Int) { page.onKnob(n); idle(900); idle(900) }
        cran(1)
        org.junit.Assert.assertEquals(1, rond.index)
        shot(b, "$theme-12-vapeur")
        // Pendant le mouvement, un appui sur la molette ne démarre rien.
        page.onKnob(1)
        org.junit.Assert.assertTrue(rond.bouge)
        page.onKnobPress()
        org.junit.Assert.assertFalse(b.snapshot.busy)
        // Robolectric joue l'animation d'un coup : on pose la position à mi-chemin pour la photo.
        rond.javaClass.getDeclaredField("pos").apply { isAccessible = true }.setFloat(rond, 1.4f)
        photo(b, "$theme-12-passage")
        idle(900)
        org.junit.Assert.assertFalse(rond.bouge)
        cran(4)
        shot(b, "$theme-12-mijoter")
        // La liste tourne : avant le premier vient le dernier.
        cran(-7)
        org.junit.Assert.assertEquals(11, rond.index)
        shot(b, "$theme-12-prelaver")
        cran(2)
        b.app.machine.preview(ready(weight = 842, temp = 70).copy(jobActive = true, jobKind = "STEAM", jobLabel = "Vapeur", jobState = "RUNNING",
            remainingMs = 900_000, totalMs = 1_200_000, elapsedMs = 300_000, jobSpeed = 1, jobTempLevel = 17, speedLevel = 1))
        shot(b, "$theme-12-vapeur-en-cours")
        b.app.machine.preview(ready())
        // « Recettes » rouvre la dernière source choisie, et reste marquée dans la barre.
        fun vue(v: View, nom: String): View? = if ((v.contentDescription == nom || (v as? android.widget.TextView)?.text == nom) && v.isShown) v
            else (v as? android.view.ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { vue(g.getChildAt(it), nom) } }
        fun toucher(nom: String) {
            var v = vue(b.window.decorView, nom)
            while (v != null && !v.isClickable) v = v.parent as? View
            v!!.performClick()
            idle()
        }
        toucher("Turbo")
        shot(b, "$theme-12-turbo")
        b.closeOverlay()
        toucher("Tout voir")
        shot(b, "$theme-12-tout-voir")
        toucher("Mijoter")
        org.junit.Assert.assertSame(page, b.current)
        org.junit.Assert.assertEquals("Mijoter", page.progs[rond.index].name)
        b.open(app.toque.ui.Section.RECIPES)
        toucher("Thermomix")
        org.junit.Assert.assertEquals(app.toque.ui.Section.THERMOMIX, b.current!!.section)
        shot(b, "$theme-2b-thermomix")
        toucher("Accueil")
        toucher("Recettes")
        org.junit.Assert.assertEquals(app.toque.ui.Section.THERMOMIX, b.current!!.section)
        toucher("Lidl")
        org.junit.Assert.assertEquals(app.toque.ui.Section.RECIPES, b.current!!.section)
        b.open(app.toque.ui.Section.SCALE)
        b.app.machine.preview(ready(weight = 180))
        idle(1500)
        shot(b, "$theme-13-balance")
        b.open(app.toque.ui.Section.SETTINGS)
        shot(b, "$theme-14-reglages")
        b.confirm("Piloter la vraie machine", "CookLog va prendre le contrôle du moteur et de la chauffe à la place de l'appli d'origine.", "Continuer", danger = true) {}
        shot(b, "$theme-15-dialogue")
        b.closeOverlay()
        b.toast("Ajoutée aux favoris", app.toque.ui.Ui.OK)
        shot(b, "$theme-16-message")
    }

    @Test
    fun clair() = tour("light")

    @Test
    fun sombre() = tour("dark")
}

/** Logo de Monsieur cuisine : l'ouverture, la boucle de chargement et les 5 couleurs. */
class CapturesLogo : Captures() {
    private fun image(name: String, w: Int, h: Int, draw: (Canvas) -> Unit) {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(0xFF0B0F17.toInt())
        draw(c)
        FileOutputStream(File(dir, "$name.png")).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun boucle() = image("logo-boucle", 6 * 220, 2 * 220) { c ->
        val logo = app.toque.ui.LogoDessin(app.toque.ui.Ui.Accent.LAVANDE)
        for ((i, t) in floatArrayOf(0.09f, 0.2f, 0.3f, 0.4f, 0.49f, 0.58f, 0.66f, 0.735f, 0.8f, 0.87f, 0.92f, 0.99f).withIndex()) {
            c.save()
            c.translate(i % 6 * 220f + 10, i / 6 * 220f + 10)
            logo.image(c, 200f, t)
            c.restore()
        }
    }

    @Test
    fun couleurs() = image("logo-couleurs", 5 * 220, 220) { c ->
        for ((i, a) in app.toque.ui.Ui.Accent.values().withIndex()) {
            c.save()
            c.translate(i * 220f + 10, 10f)
            app.toque.ui.LogoDessin(a).fixe(c, 200f)
            c.restore()
        }
    }

    @Test
    fun rose() {
        val a = activity { p -> p.theme = "light"; p.accent = "rose"; p.language = "fr"; app.toque.core.i18n.I18n.select("fr"); p.robot = "smart" }
        samples(a)
        a.app.machine.preview(ready())
        shot(a, "rose-accueil")
        a.open(app.toque.ui.Section.SETTINGS)
        shot(a, "rose-reglages")
        a.open(app.toque.ui.Section.PROGRAMS)
        a.current!!.onKnob(4)
        idle(900)
        shot(a, "rose-programmes")
        push(a, app.toque.ui.screens.AllProgramsScreen(a, (a.current as app.toque.ui.screens.ProgramsScreen).progs, 4) {})
        shot(a, "rose-tout-voir")
    }
}

/** Liaison RecipeLog avec un faux site : QR code, onglet, parties, modification, conflit, ordre et état. */
class CapturesRecipeLog : Captures() {
    private val key = "clk_" + "k".repeat(43)

    /** Faux site qui suit le contrat v1 ; rien ne sort de la machine. */
    private inner class Site : app.toque.core.recipelog.RlTransport {
        val recipes = java.util.concurrent.ConcurrentSkipListMap<Int, String>()
        val orders = java.util.concurrent.LinkedBlockingQueue<String>()
        val results = java.util.Collections.synchronizedList(ArrayList<String>())
        val byOrder = java.util.concurrent.ConcurrentHashMap<String, String>()
        val states = java.util.Collections.synchronizedList(ArrayList<String>())
        val bodies = java.util.Collections.synchronizedList(ArrayList<String>())
        @Volatile var accepted = false
        @Volatile var offline = false
        @Volatile var rights = """"lire","ecrire","etat","piloter""""

        override fun send(r: app.toque.core.recipelog.RlRequest): app.toque.core.recipelog.RlResponse {
            if (offline) throw java.net.ConnectException("hors ligne")
            fun ok(b: String, code: Int = 200) = app.toque.core.recipelog.RlResponse(code, b)
            val path = r.url.substringAfter("https://noe.example.cc/api/cooklog/v1").substringBefore('?')
            if (path.startsWith("/liaison")) return when {
                r.method == "POST" -> ok("""{"code":"K7M4Q9TX","secret":"${"s".repeat(32)}","url":"https://noe.example.cc/cooklog/relier?code=K7M4Q9TX"}""", 201)
                accepted -> ok("""{"etat":"relie","cle":"$key","robot":"rbt_12"}""")
                else -> ok("""{"etat":"attente"}""", 202)
            }
            if (r.headers["Authorization"] != "Bearer $key") return ok("""{"erreur":"cle"}""", 401)
            val id = path.substringAfterLast('/').toIntOrNull()
            return when {
                path == "/moi" -> ok("""{"site":{"nom":"RecipeLog de Noë"},"droits":[$rights],"dossier":{"id":41,"nom":"CookLog"}}""")
                path == "/recettes" && r.method == "GET" -> ok("""{"maintenant":"2026-12-29T15:40:00.000Z","recettes":[${recipes.keys.joinToString(",") { """{"id":$it,"version":${version(it)}}""" }}],
                    "ids":[${recipes.keys.joinToString(",")}],"total":${recipes.size}}""")
                path == "/recettes" -> { bodies += r.body!!; recipes[900] = stored(900, 1, r.body!!); ok(recipes[900]!!, 201) }
                path.startsWith("/recettes/") && r.method == "PUT" -> {
                    bodies += r.body!!
                    if (r.headers["If-Match"] != "\"${version(id!!)}\"") ok("""{"erreur":"conflit","serveur":${recipes[id]}}""", 409)
                    else { recipes[id] = stored(id, version(id) + 1, r.body!!); ok(recipes[id]!!) }
                }
                path.startsWith("/recettes/") -> recipes[id]?.let { if (r.headers["If-None-Match"] == "\"${version(id!!)}\"") ok("", 304) else ok(it) } ?: ok("{}", 404)
                path == "/commandes" -> { val o = orders.poll(300, TimeUnit.MILLISECONDS); ok("""{"commandes":[${o ?: ""}]}""") }
                path.endsWith("/resultat") -> { byOrder[path.split('/')[2]] = r.body!!; results += r.body!!; ok("{}") }
                path == "/ingredients" -> ok("""{"ingredients":[{"name":"Lait entier","unit":"g"},{"name":"Chocolat au lait","unit":"g"},{"name":"Oeufs","unit":"pièce"}]}""")
                path == "/etat" -> { states += r.body!!; ok("", 204) }
                else -> ok("{}", 404)
            }
        }

        fun version(id: Int) = Regex("\"version\":(\\d+)").find(recipes[id]!!)!!.groupValues[1].toInt()
        private fun stored(id: Int, version: Int, body: String) = """{"id":$id,"version":$version,""" + body.substring(1)
    }

    private fun waitFor(what: String, ok: () -> Boolean) {
        for (i in 0 until 400) { if (ok()) return; ShadowLooper.idleMainLooper(20, TimeUnit.MILLISECONDS); Thread.sleep(25) }
        org.junit.Assert.fail("attendu : $what")
    }

    private fun call(o: Any, name: String, vararg args: Any?) = o.javaClass.declaredMethods.first { it.name == name && it.parameterCount == args.size }
        .apply { isAccessible = true }.invoke(o, *args)
    private fun field(o: Any, name: String): Any? = o.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(o)

    @Test
    fun tour() {
        val a = activity { p ->
            p.theme = "light"; p.language = "fr"
            app.toque.core.i18n.I18n.select("fr")
            p.robot = "smart"; p.guidedRecipe = ""
        }
        val site = Site()
        val m = { t: String, g: Int, i: Int -> """{"text":"Verser : $t.","weigh":{"label":"$t","grams":$g,"ingredient":$i}}""" }
        fun cook(text: String, program: String, s: Int, c: Int, speed: Int = 0, reverse: Boolean = false) =
            """{"text":"$text","machine":{"program":"$program","seconds":$s,"speed":$speed,"tempC":$c,"reverse":$reverse,"accessory":"blade","pulses":0,"preheat":false}}"""
        site.recipes[812] = """{"id":812,"version":7,"title":"Riz au lait vanille","category":"Desserts","tags":["CookLog"],"servings":4,"multiplier":2,"totalMinutes":49,"notes":"Riz rond uniquement.",
            "ingredients":["800 g Lait entier","120 g Riz rond","80 g Sucre","1 gousse Vanille"],
            "ingredientsDetail":[{"name":"Lait entier","qty":800,"unit":"g","group":""},{"name":"Riz rond","qty":120,"unit":"g","group":""},{"name":"Sucre","qty":80,"unit":"g","group":""},{"name":"Vanille","qty":1,"unit":"gousse","group":""}],
            "sections":[{"name":"Cuisson","steps":[${m("Lait entier", 800, 0)},${cook("Chauffer le lait avec la gousse fendue.", "manuel", 480, 90, 1, true)},${m("Riz rond", 120, 1)},${cook("Cuire doucement.", "mijoter", 2100, 90)}]},
            {"name":"Finition","steps":[{"text":"Verser en ramequins et filmer au contact."},{"text":"Laisser refroidir au frais.","timer":{"seconds":3600}}]}]}"""
        site.recipes[813] = """{"id":813,"version":1,"title":"Pâte à brioche","category":"Pains","sections":[{"name":"","steps":[${cook("Pétrir.", "petrir", 120, 0)}]}]}"""
        samples(a)
        a.app.machine.preview(ready())
        val link = a.app.recipeLog
        link.transport = site

        a.open(app.toque.ui.Section.RECIPELOG)
        shot(a, "rl-01-non-relie")
        a.open(app.toque.ui.Section.SETTINGS)
        val settings = a.current as app.toque.ui.screens.SettingsScreen
        settings.showRecipeLog()
        shot(a, "rl-02-reglages")
        call(settings, "connectRecipeLog", "http://noe.example.cc")
        org.junit.Assert.assertNull(link.pairing)
        call(settings, "connectRecipeLog", "noe.example.cc")
        waitFor("QR code") { link.pairing?.code == "K7M4Q9TX" }
        shot(a, "rl-03-qr")
        org.junit.Assert.assertFalse(link.linked)
        site.accepted = true
        waitFor("relié") { link.linked && a.app.recipes.get("rl-812") != null && a.app.recipes.index.entries.any { it.id == "rl-813" } }
        org.junit.Assert.assertEquals("RecipeLog de Noë", link.siteName)
        idle(300)
        shot(a, "rl-04-relie")

        a.open(app.toque.ui.Section.RECIPELOG)
        waitFor("synchro finie") { !link.syncing }
        shot(a, "rl-05-onglet")
        // Une synchro Lidl ne touche pas aux recettes RecipeLog.
        a.app.recipes.replaceAll(SAMPLES)
        org.junit.Assert.assertNotNull(a.app.recipes.get("rl-812"))
        val sheet = app.toque.ui.screens.RecipeScreen(a, a.app.recipes.get("rl-812")!!)
        push(a, sheet)
        shot(a, "rl-06-fiche")
        call(sheet, "showTab", 1)
        shot(a, "rl-07-parties")

        // ---- modifier
        call(sheet, "edit", "812")
        var edit = a.current as app.toque.ui.screens.RecipeEditScreen
        shot(a, "rl-08-modifier")
        call(edit, "editStep", 0, 1)
        shot(a, "rl-09-etape-programme")
        val step = a.current as app.toque.ui.screens.StepEditScreen
        call(step, "set", (field(step, "machine") as app.toque.editeur.Machine).copy(speed = 9), false)
        org.junit.Assert.assertEquals("3 au plus en chauffe", 3, (field(step, "machine") as app.toque.editeur.Machine).speed)
        call(step, "finish")
        org.junit.Assert.assertSame(edit, a.current)
        call(edit, "editStep", 0, 0)
        shot(a, "rl-10-etape-pesee")
        a.back()
        org.junit.Assert.assertSame(edit, a.current)
        // Rien n'est perdu d'un appui sur Retour ou sur le menu.
        a.back()
        org.junit.Assert.assertTrue(a.overlayShown)
        shot(a, "rl-11-quitter")
        a.closeOverlay()
        a.open(app.toque.ui.Section.HOME)
        org.junit.Assert.assertSame(edit, a.current)
        a.closeOverlay()

        // Sans Internet : brouillon gardé.
        site.offline = true
        call(edit, "save")
        waitFor("brouillon") { link.store.draft("812") != null }
        idle(200)
        shot(a, "rl-12-hors-ligne")
        org.junit.Assert.assertTrue(site.bodies.isEmpty())
        site.offline = false

        // Changée entre-temps dans RecipeLog : les deux versions.
        site.recipes[812] = site.recipes[812]!!.replaceFirst("\"version\":7", "\"version\":8").replaceFirst("120 g Riz rond", "130 g Riz rond")
        call(edit, "save")
        waitFor("conflit") { a.current is app.toque.ui.screens.ConflictScreen }
        shot(a, "rl-13-conflit")
        org.junit.Assert.assertEquals(8, site.version(812))
        call(a.current!!, "keepMine")
        waitFor("enregistrée") { a.current is app.toque.ui.screens.RecipeScreen && site.version(812) == 9 }
        org.junit.Assert.assertNull(link.store.draft("812"))
        org.junit.Assert.assertEquals(3, a.app.recipes.get("rl-812")!!.steps[1].machine!!.speed)

        // Photo ajoutée ailleurs : la version monte, mais il n'y a rien à choisir et la photo reste.
        val before = app.toque.core.recipelog.RlRecipes.draft(link.store.get("812")!!)
        site.recipes[812] = site.recipes[812]!!.replaceFirst("\"version\":9", "\"version\":10,\"hasImage\":true")
        val saved = link.save(before.copy(title = "Riz au lait"))
        org.junit.Assert.assertTrue(saved is app.toque.recipes.RecipeLogLink.Saved.Done)
        org.junit.Assert.assertEquals(11, site.version(812))

        // ---- créer
        a.open(app.toque.ui.Section.RECIPELOG)
        push(a, app.toque.ui.screens.RecipeEditScreen(a, app.toque.core.recipelog.RlDraft()))
        edit = a.current as app.toque.ui.screens.RecipeEditScreen
        call(edit, "save")
        org.junit.Assert.assertEquals("pas de nom", 4, site.bodies.size)
        (field(edit, "name") as android.widget.EditText).setText("Crème anglaise")
        (field(edit, "ingredients") as app.toque.ui.screens.IngredientBlocks).run {
            add(app.toque.core.recipelog.RlItem("Lait entier", "500"))
            add(app.toque.core.recipelog.RlItem("Crème"), heading = true)
            add(app.toque.core.recipelog.RlItem("Jaunes d'œufs", "6", "pièce"))
            add(app.toque.core.recipelog.RlItem("Sel", "", "QS"))
        }
        shot(a, "rl-14-nouvelle")
        call(edit, "save")
        waitFor("créée") { a.app.recipes.get("rl-900") != null && a.current is app.toque.ui.screens.RecipeScreen }
        org.junit.Assert.assertEquals("Crème anglaise", a.app.recipes.get("rl-900")!!.title)

        // ---- ouvrir sur le robot : rien ne démarre, un ordre ne sert qu'une fois
        val open = """{"id":"cmd_1","type":"ouvrir","recette":812,"multiplier":2,"expireDansS":300}"""
        site.orders += open
        waitFor("ouverte") { a.current is app.toque.ui.screens.CookScreen }
        shot(a, "rl-15-ouverte")
        val opened = a.current as app.toque.ui.screens.CookScreen
        org.junit.Assert.assertEquals(0, opened.index)
        org.junit.Assert.assertEquals(2.0, opened.factor, 1e-9)
        org.junit.Assert.assertFalse(a.snapshot.busy)
        waitFor("résultat") { site.results.size == 1 }
        org.junit.Assert.assertEquals("""{"resultat":"ok"}""", site.results[0])
        a.home()
        site.orders += open
        site.orders += """{"id":"cmd_2","type":"ouvrir","recette":812,"multiplier":1,"expireDansS":0}"""
        site.orders += """{"id":"cmd_3","type":"lancer","recette":812,"etape":"1.2","expireDansS":30}"""
        waitFor("trois réponses") { site.results.size == 4 }
        org.junit.Assert.assertEquals("""{"resultat":"ok"}""", site.byOrder["cmd_1"])
        org.junit.Assert.assertEquals("""{"resultat":"expire"}""", site.byOrder["cmd_2"])
        org.junit.Assert.assertTrue(site.byOrder["cmd_3"], site.byOrder["cmd_3"]!!.contains("pas activé"))
        org.junit.Assert.assertTrue(a.current is app.toque.ui.screens.HomeScreen)
        a.app.machine.preview(ready().copy(jobActive = true, jobState = "RUNNING", jobKind = "MANUAL"))
        site.orders += """{"id":"cmd_4","type":"ouvrir","recette":812,"multiplier":1,"expireDansS":300}"""
        waitFor("refus en marche") { site.results.size == 5 }
        org.junit.Assert.assertTrue(site.results[4], site.results[4].contains("refuse"))
        a.app.machine.preview(ready())
        org.junit.Assert.assertTrue(site.states.any { "\"etat\":\"repos\"" in it })

        // ---- contrôle à distance
        fun layer() = field(a.window.decorView.let { field(a, "distance")!! }, "layer")
        fun press(text: String) {
            fun find(v: View): View? = if (v.isClickable && v is android.widget.LinearLayout && app.toque.ui.Ui.buttonText(v)?.text == text) v
                else (v as? android.view.ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { find(g.getChildAt(it)) } }
            val b = find(layer() as View)
            org.junit.Assert.assertNotNull(text, b)
            b!!.performClick()
        }
        fun order(id: String, type: String, more: String = "", s: Int = 30) { site.orders += """{"id":"$id","type":"$type","expireDansS":$s$more}""" }
        fun answer(id: String): String { waitFor("réponse à $id") { site.byOrder[id] != null }; return site.byOrder[id]!! }
        order("d1", "demander_distance", s = 120)
        waitFor("demande affichée") { layer() != null }
        idle(300)
        shot(a, "rl-17-demande")
        press("Refuser")
        org.junit.Assert.assertTrue(answer("d1").contains("Refusé sur le robot"))
        org.junit.Assert.assertFalse(link.session.active)
        order("d2", "demander_distance", s = 120)
        waitFor("demande affichée") { layer() != null }
        press("Accepter")
        org.junit.Assert.assertEquals("""{"resultat":"ok"}""", answer("d2"))
        org.junit.Assert.assertTrue(link.session.active)
        waitFor("état envoyé") { site.states.any { "\"actif\":true" in it } }
        idle(300)
        shot(a, "rl-18-bandeau")
        // Une pesée ne se lance pas ; couvercle ouvert : refus tout de suite.
        order("l1", "lancer", ""","recette":812,"etape":"1.1","multiplier":1""")
        org.junit.Assert.assertTrue(answer("l1").contains("pas de programme"))
        a.app.machine.preview(ready().copy(lidOpen = true))
        order("l2", "lancer", ""","recette":812,"etape":"1.2","multiplier":1""")
        org.junit.Assert.assertTrue(answer("l2").contains("couvercle est ouvert"))
        a.app.machine.preview(ready())
        a.sounds.volume = 0
        order("l0", "lancer", ""","recette":812,"etape":"1.2","multiplier":1""")
        org.junit.Assert.assertTrue(answer("l0").contains("son du robot est coupé"))
        a.sounds.volume = a.sounds.maxVolume / 2
        order("l3", "lancer", ""","recette":812,"etape":"1.2","multiplier":1""")
        waitFor("compte à rebours") { layer() != null || site.byOrder["l3"] != null }
        org.junit.Assert.assertNull(site.byOrder["l3"])
        idle(2_100)
        shot(a, "rl-19-compte")
        press("Annuler")
        org.junit.Assert.assertTrue(answer("l3").contains("Annulé sur le robot"))
        // Couvercle ouvert pendant le compte : rien ne part.
        order("l4", "lancer", ""","recette":812,"etape":"1.2","multiplier":1""")
        waitFor("compte à rebours") { layer() != null }
        a.app.machine.preview(ready().copy(lidOpen = true))
        org.junit.Assert.assertTrue(answer("l4").contains("couvercle est ouvert"))
        a.app.machine.preview(ready())
        // Arrêt reçu pendant le compte.
        order("l5", "lancer", ""","recette":812,"etape":"1.2","multiplier":1""")
        waitFor("compte à rebours") { layer() != null }
        order("s1", "arreter")
        org.junit.Assert.assertTrue(answer("l5").contains("Arrêté depuis RecipeLog"))
        // Veille : l'arrêt part toujours, même si l'écran se croit au repos (départ plus récent que le dernier état).
        val sent = ArrayList<Int>()
        val pilot = field(a.app.machine, "service")
        fun pilot(m: Any?) = a.app.machine.javaClass.getDeclaredField("service").apply { isAccessible = true }.set(a.app.machine, m)
        pilot(android.os.Messenger(android.os.Handler(android.os.Looper.getMainLooper()) { m ->
            sent += m.what
            m.replyTo?.send(android.os.Message.obtain(null, app.toque.machine.Ipc.REPLY, m.arg1, 0).apply { data = app.toque.machine.Ipc.verdictToBundle(app.toque.core.machine.Verdict.OK) })
            true
        }))
        org.junit.Assert.assertFalse(a.snapshot.busy)
        order("v1", "veille")
        org.junit.Assert.assertEquals("""{"resultat":"ok"}""", answer("v1"))
        org.junit.Assert.assertTrue("arrêt envoyé", app.toque.machine.Ipc.STOP in sent)
        org.junit.Assert.assertEquals(true, field(a, "sleeping"))
        // CookLog pas affiché : l'arrêt part quand même.
        sent.clear()
        link.remote = null
        order("v2", "veille")
        org.junit.Assert.assertTrue(answer("v2").contains("arrêté"))
        org.junit.Assert.assertTrue("arrêt envoyé", app.toque.machine.Ipc.STOP in sent)
        link.remote = field(a, "distance") as app.toque.recipes.RecipeLogLink.RemoteUi
        pilot(pilot)
        a.wakeScreen("essai")
        // Gestion : refusée en cuisson.
        a.app.machine.preview(ready().copy(jobActive = true, jobState = "PAUSED", jobKind = "MANUAL"))
        idle(200)
        order("g1", "redemarrer_appli")
        org.junit.Assert.assertTrue(answer("g1").contains("cuisson"))
        a.app.machine.preview(ready())
        a.open(app.toque.ui.Section.SETTINGS)
        (a.current as app.toque.ui.screens.SettingsScreen).showRecipeLog()
        idle(300)
        shot(a, "rl-20-reglages-distance")
        order("f1", "fin_distance")
        org.junit.Assert.assertEquals("""{"resultat":"ok"}""", answer("f1"))
        org.junit.Assert.assertFalse(link.session.active)

        // ---- liaison coupée : les recettes restent
        link.unlink()
        org.junit.Assert.assertEquals("", a.prefs.recipelogKey)
        org.junit.Assert.assertNotNull(a.app.recipes.get("rl-812"))
        a.open(app.toque.ui.Section.RECIPELOG)
        shot(a, "rl-16-copie")
    }
}

/** Style Encre : logo d'attente, bulle « ? », fin de cuisson. */
class CapturesStyle : Captures() {
    private fun champ(o: Any, nom: String) = o.javaClass.getDeclaredField(nom).apply { isAccessible = true }

    private fun tour(theme: String) {
        val a = activity { p ->
            p.theme = theme; p.language = "fr"; app.toque.core.i18n.I18n.select("fr"); p.robot = "smart"; p.guidedRecipe = ""
        }
        a.app.machine.preview(ready())
        a.open(app.toque.ui.Section.RECIPES)
        val recettes = a.current!!
        shot(a, "$theme-style-1-chargement") {
            (champ(recettes, "empty").get(recettes) as View).visibility = View.GONE
            champ(recettes, "attente").get(recettes) as View
        }
        samples(a)

        a.open(app.toque.ui.Section.SETTINGS)
        val r = a.current as app.toque.ui.screens.SettingsScreen
        champ(r, "syncing").set(r, true)
        r.onSnapshot(a.snapshot)
        for ((page, nom) in listOf("Recettes Lidl" to "2-synchro", "RecipeLog" to "3-recipelog", "Sécurité" to "4-securite", "Mises à jour" to "5-mise-a-jour", "Outils" to "8-outils")) {
            val pages = champ(r, "pages").get(r) as List<*>
            champ(r, "page").set(r, pages.indexOfFirst { p -> champ(p!!, "title").get(p) == page })
            r.javaClass.getDeclaredMethod("renderMenu").apply { isAccessible = true }.invoke(r)
            if (nom == "2-synchro") {
                (champ(r, "syncText").get(r) as android.widget.TextView).text = app.toque.core.i18n.tr("Synchronisation en cours… La première fois dure 15 à 30 minutes ; les recettes arrivent au fur et à mesure.")
                shot(a, "$theme-style-$nom") { champ(r, "syncLogo").get(r) as View }
            } else shot(a, "$theme-style-$nom")
        }
        // La synchro ne s'anime pas pendant une cuisson.
        val logo = champ(r, "syncLogo").get(r) as View
        org.junit.Assert.assertEquals(View.VISIBLE, logo.visibility)
        val cuisson = ready(weight = 842, temp = 70).copy(jobActive = true, jobKind = "MANUAL", jobLabel = "Cuisson manuelle", jobState = "RUNNING",
            remainingMs = 2_000, totalMs = 300_000, elapsedMs = 298_000, jobSpeed = 2, jobTempLevel = 11, speedLevel = 2)
        a.app.machine.preview(cuisson)
        idle()
        org.junit.Assert.assertEquals(View.GONE, logo.visibility)
        champ(r, "syncing").set(r, false)

        a.open(app.toque.ui.Section.PROGRAMS)
        a.app.machine.preview(cuisson.copy(jobState = "FINISHED", remainingMs = 0, elapsedMs = 300_000))
        shot(a, "$theme-style-6-fin-de-cuisson")
        a.app.machine.preview(ready())

        a.open(app.toque.ui.Section.SETTINGS)
        idle(400)
        // La bulle est une fenêtre à part : on la dessine à sa place sur la capture.
        val racine = a.window.decorView
        fun aide(v: View): View? = if (v.contentDescription == "Aide" && v.isShown) v
            else (v as? android.view.ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { aide(g.getChildAt(it)) } }
        val bouton = aide(racine)
        org.junit.Assert.assertNotNull("bouton d'aide", bouton)
        bouton!!.performClick()
        idle(600)
        val ombre = org.robolectric.Shadows.shadowOf(org.robolectric.RuntimeEnvironment.getApplication())
        val popup = ombre.latestPopupWindow
        org.junit.Assert.assertTrue(popup.isShowing)
        val contenu = popup.contentView
        contenu.measure(View.MeasureSpec.makeMeasureSpec(popup.width, View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED)
        contenu.layout(0, 0, contenu.measuredWidth, contenu.measuredHeight)
        idle(600)
        val bmp = Bitmap.createBitmap(1280, 800, Bitmap.Config.ARGB_8888)
        val cv = Canvas(bmp)
        racine.draw(cv)
        val xy = IntArray(2).also { bouton.getLocationInWindow(it) }
        cv.translate((xy[0] + (bouton.width - popup.width) / 2f).coerceIn(0f, 1280f - popup.width), (xy[1] + bouton.height).toFloat())
        contenu.draw(cv)
        FileOutputStream(File(dir, "$theme-style-7-bulle.png")).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        // Changer d'écran ferme la bulle.
        a.home()
        idle()
        org.junit.Assert.assertFalse(popup.isShowing)
    }

    @Test
    fun clair() = tour("light")

    @Test
    fun sombre() = tour("dark")
}

/** Minuteurs partout, reprise, carnet, enregistrement… : parcours des nouveautés, avec leurs captures. */
class CapturesNouveautes : Captures() {
    private fun job(label: String, elapsed: Long, total: Long, state: String = "RUNNING", temp: Int = 95) = ready(weight = 0, temp = temp).copy(
        jobActive = true, jobKind = "MANUAL", jobLabel = label, jobState = state, elapsedMs = elapsed, totalMs = total, remainingMs = total - elapsed,
        jobSpeed = 1, jobTempLevel = app.toque.core.machine.TemperatureTable.SMART.levelFor(100))
    private fun call(o: Any, name: String, vararg args: Any) = o.javaClass.declaredMethods.first { it.name == name && it.parameterCount == args.size }
        .apply { isAccessible = true }.invoke(o, *args)
    private fun smart(theme: String = "sombre", more: (Prefs) -> Unit = {}) = activity { p ->
        p.theme = theme; p.language = "fr"; app.toque.core.i18n.I18n.select("fr"); p.robot = "smart"; more(p)
    }
    private val level get() = app.toque.core.machine.TemperatureTable.SMART.levelFor(100)
    private fun manual(ms: Long) = app.toque.core.machine.Programs.manual(1, level, app.toque.core.protocol.Direction.CLOCKWISE, ms)

    @Test fun minuteursEtVeille() {
        val a = smart()
        samples(a)
        a.app.machine.preview(ready())
        shot(a, "neuf-01-accueil")
        app.toque.ui.Feuilles.minuteurs(a)
        shot(a, "neuf-02-minuteurs-vide")
        a.closeOverlay()
        org.junit.Assert.assertTrue(a.startTimer("Pain au four", app.toque.core.recipes.StepTimer(35 * 60)))
        a.startTimer("Repos de la pâte", app.toque.core.recipes.StepTimer(10 * 60)); a.startTimer("Œufs", app.toque.core.recipes.StepTimer(60))
        a.timers.list[1].pause()
        app.toque.ui.Feuilles.minuteurs(a)
        shot(a, "neuf-03-minuteurs")
        a.closeOverlay()
        a.app.cuisine.plan(app.toque.core.cooking.ReadyPlan("s1", "Risotto aux champignons", 1.0, System.currentTimeMillis() + 90 * 60_000L, 35))
        a.open(app.toque.ui.Section.PROGRAMS)
        shot(a, "neuf-04-programmes-minuteur")
        val prog = a.current as app.toque.ui.screens.ProgramsScreen
        prog.choisir(app.toque.core.recipes.StepMachine(app.toque.core.recipes.StepProgram.EGGS, 600))
        shot(a, "neuf-05-oeufs")
        // Trop de minuteurs : refusé, aucun n'est remplacé.
        org.junit.Assert.assertTrue(a.startTimer("Riz", app.toque.core.recipes.StepTimer(900)))
        org.junit.Assert.assertFalse(a.startTimer("De trop", app.toque.core.recipes.StepTimer(900)))
        a.stopTimer(a.timers.list.last()); idle(6_000)
        val veille = a.javaClass.getDeclaredField("sleepView").apply { isAccessible = true }.get(a) as app.toque.ui.SleepView
        call(a, "sleepScreen")
        veille.refresh(a.app.cuisine, java.util.Calendar.getInstance().apply { set(java.util.Calendar.HOUR_OF_DAY, 15) })
        shot(a, "neuf-06-veille")
        call(a, "wakeScreen", "essai")
        idle(61_000)
        org.junit.Assert.assertEquals("Œufs", a.timers.ringing!!.label)
        shot(a, "neuf-07-sonnerie")
        a.stopTimer(a.timers.ringing!!)
        org.junit.Assert.assertEquals(2, a.timers.list.size)
        // Tout est dans le fichier, prêt pour le prochain démarrage.
        a.app.cuisine.saveTimers(); a.app.cuisine.flush()
        val again = Cuisine(a.app)
        org.junit.Assert.assertEquals(listOf("Pain au four", "Repos de la pâte"), again.timers.list.map { it.label })
        org.junit.Assert.assertEquals("Risotto aux champignons", again.plan!!.title)
        // L'heure de commencer arrive.
        a.app.cuisine.plan(app.toque.core.cooking.ReadyPlan("s1", "Risotto aux champignons", 1.0, System.currentTimeMillis() + 30 * 60_000L, 35))
        idle(1_000)
        shot(a, "neuf-08-heure-de-commencer")
        org.junit.Assert.assertFalse("rien ne démarre", a.snapshot.busy)
        a.openPlan()
        org.junit.Assert.assertTrue(a.current is app.toque.ui.screens.RecipeScreen)
        shot(a, "neuf-09-fiche")
        app.toque.ui.Feuilles.horaire(a, RISOTTO, 1.0)
        shot(a, "neuf-10-horaire")
        a.closeOverlay()
        call(a.current!!, "setFactor", 3.0)
        shot(a, "neuf-11-bol-trop-plein")
        push(a, app.toque.ui.screens.WeighAllScreen(a, RISOTTO))
        a.app.machine.preview(ready(weight = 0)); a.app.machine.preview(ready(weight = 22))
        shot(a, "neuf-12-tout-peser")
        repeat(app.toque.core.recipes.Quantities.weighable(RISOTTO.allIngredients).size) { a.current!!.onKnobPress(); idle() }
        org.junit.Assert.assertTrue("revenu à la fiche", a.current is app.toque.ui.screens.RecipeScreen)
    }

    @Test fun cuissonCoupeeEtCarnet() {
        val a = smart("clair")
        samples(a)
        a.app.machine.preview(ready())
        val k = a.app.cuisine
        // Une cuisson libre pendant qu'on enregistre sa recette.
        push(a, app.toque.ui.screens.RecorderScreen(a))
        shot(a, "neuf-20-enregistrer-vide")
        a.app.machine.preview(ready(weight = 412))
        val name = a.current!!.javaClass.getDeclaredField("name").apply { isAccessible = true }.get(a.current) as android.widget.EditText
        name.setText("carottes")
        call(a.current!!, "addWeigh")
        k.recorder!!.ingredient("1 oignon"); k.recorder!!.gesture("Racler les bords")
        val spec = manual(12 * 60_000L)
        k.started(spec, null)
        for (i in 0..40) { a.app.machine.preview(job(spec.label, i * 18_000L, spec.totalMs, temp = minOf(100, 37 + i * 3))); idle(10_000) }
        a.app.machine.preview(job(spec.label, spec.totalMs, spec.totalMs, "FINISHED"))
        org.junit.Assert.assertEquals(3, k.recorder!!.steps.size)
        shot(a, "neuf-21-enregistrer")
        a.open(app.toque.ui.Section.MANUAL)
        shot(a, "neuf-22-fin-garder-au-chaud")
        app.toque.ui.Feuilles.gardeAuChaud(a)
        shot(a, "neuf-23-garder-au-chaud")
        a.closeOverlay()
        a.app.machine.preview(ready())
        k.keep(app.toque.core.cooking.Preset("Béchamel", app.toque.core.recipes.StepMachine(seconds = 600, speed = 3, tempC = 90)))
        app.toque.ui.Feuilles.reglages(a, app.toque.core.recipes.StepMachine(seconds = 60, speed = 2)) {}
        shot(a, "neuf-24-mes-reglages")
        a.closeOverlay()
        push(a, app.toque.ui.screens.JournalScreen(a))
        shot(a, "neuf-25-carnet")
        a.open(app.toque.ui.Section.MANUAL)
        push(a, app.toque.ui.screens.RecorderScreen(a))
        call(a.current!!, "finishRecipe")
        idle()
        org.junit.Assert.assertNull(k.recorder)
        org.junit.Assert.assertEquals("le brouillon est déjà écrit", 1, a.app.recipeLog.store.drafts().size)
        shot(a, "neuf-26-brouillon")

        // Recette guidée : on change de partie pendant la cuisson, rien n'est oublié.
        a.open(app.toque.ui.Section.RECIPES)
        val at = RISOTTO.steps.indexOfLast { it.machine != null }
        push(a, app.toque.ui.screens.CookScreen(a, RISOTTO, at))
        val o = app.toque.core.cooking.JobOrigin("s1", at)
        val cook = RISOTTO.steps[at].machine!!.toJob("Étape · Risotto")!!
        k.started(cook, o)
        (a.current as app.toque.ui.screens.CookScreen).adopt(o)
        a.app.machine.preview(job(cook.label, 60_000, cook.totalMs)); a.app.machine.preview(job(cook.label, 300_000, cook.totalMs))
        // Coupure : l'appli repart de ses fichiers.
        k.flush()
        val after = Cuisine(a.app)
        org.junit.Assert.assertNull("rien n'est proposé avant que la base soit prête", after.tracker.interrupted)
        // Le pilote redémarre sans son programme : la reprise est proposée, jamais lancée.
        a.app.machine.preview(ready(temp = 80))
        idle(500)
        org.junit.Assert.assertEquals(o, k.tracker.interrupted!!.origin)
        org.junit.Assert.assertTrue(a.overlayShown)
        shot(a, "neuf-27-reprise")
        call(a, "resumeJob", k.tracker.interrupted!!.rest!!, k.tracker.interrupted!!.restOrigin!!)
        idle()
        org.junit.Assert.assertEquals(at, (a.current as app.toque.ui.screens.CookScreen).index)
    }
}

/** Demandes de Noë après l'essai sur le robot (2026-12-31) : molette, sons, barre, diagnostic, bol chaud. */
class CapturesRetours : Captures() {
    private fun smart(theme: String = "dark") = activity { p ->
        p.theme = theme; p.robot = "smart"; p.guidedRecipe = ""
    }
    private fun champ(o: Any, nom: String) = o.javaClass.getDeclaredField(nom).apply { isAccessible = true }
    private fun texte(o: Any, nom: String) = (champ(o, nom).get(o) as android.widget.TextView).text.toString()
    private fun cran(a: MainActivity, key: Int, at: Long) {
        a.dispatchKeyEvent(android.view.KeyEvent(at, at, android.view.KeyEvent.ACTION_DOWN, key, 0))
        a.dispatchKeyEvent(android.view.KeyEvent(at, at + 1, android.view.KeyEvent.ACTION_UP, key, 0))
    }
    private val droite = android.view.KeyEvent.KEYCODE_DPAD_RIGHT
    private val gauche = android.view.KeyEvent.KEYCODE_DPAD_LEFT
    private fun page(a: MainActivity, titre: String) {
        val r = a.current!!
        val pages = champ(r, "pages").get(r) as List<*>
        val n = pages.indexOfFirst { p -> champ(p!!, "title").get(p) == titre }
        org.junit.Assert.assertTrue("page $titre", n >= 0)
        champ(r, "page").set(r, n)
        r.javaClass.getDeclaredMethod("renderMenu").apply { isAccessible = true }.invoke(r)
    }
    private fun textes(v: View): List<String> = if (!v.isShown) emptyList() else
        listOfNotNull((v as? android.widget.TextView)?.text?.toString()) +
            ((v as? android.view.ViewGroup)?.let { g -> (0 until g.childCount).flatMap { textes(g.getChildAt(it)) } } ?: emptyList())

    @Test fun moletteTresVite() {
        val a = smart()
        a.app.machine.preview(ready())
        push(a, app.toque.ui.screens.KnobScreen(a))
        var t = android.os.SystemClock.uptimeMillis()
        // 200 crans à droite toutes les 5 ms, bien plus vite qu'une main, puis 120 à gauche.
        repeat(200) { t += 5; cran(a, droite, t); if (it % 7 == 0) idle(16) }
        t += 300
        repeat(120) { t += 5; cran(a, gauche, t) }
        idle(300)
        org.junit.Assert.assertEquals("200", texte(a.current!!, "right"))
        org.junit.Assert.assertEquals("120", texte(a.current!!, "left"))
        t += 300; cran(a, android.view.KeyEvent.KEYCODE_ENTER, t); idle(100)
        org.junit.Assert.assertEquals("1", texte(a.current!!, "press"))
        shot(a, "retour-01-molette")
    }

    @Test fun reglages() {
        val application = org.robolectric.RuntimeEnvironment.getApplication()
        org.robolectric.Shadows.shadowOf(application.packageManager).installPackage(android.content.pm.PackageInfo().apply { packageName = "nu.nav.bar" })
        val a = smart()
        a.app.machine.preview(ready())
        shot(a, "retour-00-accueil")
        org.junit.Assert.assertFalse("Mon frigo caché", textes(a.window.decorView).any { it.contains("frigo", true) })
        a.open(app.toque.ui.Section.SETTINGS)
        val vus = textes(a.window.decorView)
        org.junit.Assert.assertFalse(vus.any { it.contains("Langue") || it == "Date et heure" })
        shot(a, "retour-02-affichage")
        page(a, "Outils")
        org.junit.Assert.assertTrue(textes(a.window.decorView).containsAll(listOf("Cacher la barre", "Remettre la barre")))
        page(a, "Molette"); shot(a, "retour-03-molette-reglages")
        page(a, "Sons"); shot(a, "retour-04-sons")
        push(a, app.toque.ui.screens.SoundsScreen(a))
        shot(a, "retour-05-choisir-sons")
        a.open(app.toque.ui.Section.SETTINGS)
        push(a, app.toque.ui.screens.DiagnosticsScreen(a))
        a.app.machine.preview(ready(weight = 412, temp = 31).copy(rxFrames = 1200))
        shot(a, "retour-06-diagnostic")
        a.app.log.write("essai", "ligne de journal")
        push(a, app.toque.ui.screens.LogScreen(a))
        shot(a, "retour-07-journal")
    }

    @Test fun bolChaud() {
        val a = smart()
        val job = ready(temp = 95).copy(jobActive = true, jobKind = "MANUAL", jobLabel = "Soupe", jobState = "RUNNING",
            remainingMs = 2_000, totalMs = 300_000, elapsedMs = 298_000, jobSpeed = 2, jobTempLevel = 11, speedLevel = 2)
        a.app.machine.preview(job); idle(500)
        fun averti() = textes(a.window.decorView).contains("Attention, bol chaud")
        org.junit.Assert.assertFalse("pas pendant la cuisson", averti())
        a.app.machine.preview(ready(temp = 95)); idle(500)
        org.junit.Assert.assertTrue(averti())
        shot(a, "retour-08-bol-chaud", frames = 10)
        idle(10_000)
        org.junit.Assert.assertFalse("se ferme tout seul", averti())
        org.junit.Assert.assertTrue("la pastille reste", textes(a.window.decorView).any { it.startsWith("Bol chaud") })
        shot(a, "retour-09-pastille")
        a.app.machine.preview(ready(temp = 94).copy(lidOpen = true)); idle(500)
        org.junit.Assert.assertFalse("pas deux fois de suite", averti() && a.snapshot.actualTempC < 60)
        a.app.machine.preview(ready(temp = 40)); idle(500)
        org.junit.Assert.assertFalse(a.hotBowl.hot)
        org.junit.Assert.assertFalse(averti())
    }

    @Test fun clair() {
        val a = smart("light")
        a.app.machine.preview(ready())
        push(a, app.toque.ui.screens.KnobScreen(a))
        shot(a, "retour-10-molette-clair")
        push(a, app.toque.ui.screens.SoundsScreen(a))
        shot(a, "retour-11-sons-clair")
    }
}
