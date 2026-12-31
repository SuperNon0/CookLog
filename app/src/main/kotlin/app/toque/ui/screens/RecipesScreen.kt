package app.toque.ui.screens

import android.content.Context
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import app.toque.Prefs
import app.toque.core.i18n.I18n
import app.toque.core.i18n.tr
import app.toque.core.recipelog.RlDraft
import app.toque.core.recipelog.RlRecipes
import app.toque.core.recipes.Cookidoo
import app.toque.core.recipes.RecipeFilter
import app.toque.core.recipes.SearchIndex
import app.toque.ui.Anim
import app.toque.ui.Icon
import app.toque.ui.ImageLoader
import app.toque.ui.LogoView
import app.toque.ui.MainActivity
import app.toque.ui.RecipeCard
import app.toque.ui.Screen
import app.toque.ui.Section
import app.toque.ui.Ui
import app.toque.ui.tap
import java.util.concurrent.Executors

/**
 * Catalogue des recettes Lidl : recherche instantanée tolérante (accents, pluriels, fautes de
 * frappe), filtres, et recherche par ingrédients (séparés par des virgules).
 */
class RecipesScreen(
    a: MainActivity,
    private var focusSearch: Boolean = false,
    private val favorites: Boolean = false,
    private val origin: Origin = Origin.LIDL,
) : Screen(a) {
    /** Catalogue Lidl, recettes du site RecipeLog, ou recettes Thermomix converties : un onglet chacun. */
    enum class Origin { LIDL, RECIPELOG, THERMOMIX }

    private val thermomix = origin == Origin.THERMOMIX
    private val recipelog = origin == Origin.RECIPELOG
    private val link get() = a.app.recipeLog
    override val title = when {
        recipelog -> tr("RecipeLog")
        thermomix -> tr("Recettes Thermomix")
        favorites -> tr("Favoris")
        else -> tr("Recettes")
    }
    override val section = when (origin) {
        Origin.LIDL -> Section.RECIPES
        Origin.RECIPELOG -> Section.RECIPELOG
        Origin.THERMOMIX -> Section.THERMOMIX
    }
    override val subtitle: String
        get() = when {
            !recipelog -> ""
            link.syncing -> tr("Synchronisation…")
            !link.linked -> if (a.app.recipes.index.entries.any { it.id.startsWith(RlRecipes.ID_PREFIX) }) tr("Non relié : copie gardée sur le robot") else ""
            link.problem.isNotEmpty() -> link.problem
            a.prefs.recipelogSyncMs > 0 -> tr("À jour le %s", java.text.SimpleDateFormat("dd/MM HH:mm", I18n.locale).format(java.util.Date(a.prefs.recipelogSyncMs)))
            else -> ""
        }

    private val base = when (origin) {
        Origin.RECIPELOG -> RecipeFilter(idPrefix = RlRecipes.ID_PREFIX)
        Origin.THERMOMIX -> RecipeFilter(idPrefix = Cookidoo.ID_PREFIX)
        // Les favoris de RecipeLog restent avec les autres favoris.
        Origin.LIDL -> RecipeFilter(excludePrefixes = if (favorites) listOf(Cookidoo.ID_PREFIX) else listOf(Cookidoo.ID_PREFIX, RlRecipes.ID_PREFIX))
    }
    private var filter = base.copy(favoritesOnly = favorites)
    private var query = ""
    private var results: List<SearchIndex.Hit> = emptyList()
    private var generation = 0
    private lateinit var input: EditText
    private lateinit var chips: LinearLayout
    private lateinit var grid: GridView
    private lateinit var count: TextView
    private lateinit var empty: LinearLayout
    private lateinit var emptyText: TextView
    private lateinit var clear: FrameLayout
    private val adapter = Adapter()
    private var unsub: (() -> Unit)? = null
    /** La grille arrive case par case en ouvrant la page, pas au retour d'une fiche ni pendant la recherche. */
    private var arrivee = false
    private lateinit var attente: LinearLayout
    private var unsubLink: (() -> Unit)? = null
    private lateinit var newButton: LinearLayout
    private lateinit var linkButton: LinearLayout
    private val runSearch = Runnable { search() }

    override fun build(): View {
        val root = Ui.vertical(c)
        root.setPadding(Ui.u(24), Ui.u(2), Ui.u(22), 0)

        val bar = Ui.horizontal(c)
        val field = Ui.horizontal(c)
        field.setPadding(Ui.u(20), 0, Ui.u(8), 0)
        field.background = Ui.carte()
        Ui.lift(field, 2f)
        field.addView(Icon(c, Icon.Kind.SEARCH, Ui.TEXT2).apply { strokeWidth = 2.1f }, LinearLayout.LayoutParams(Ui.u(23), Ui.u(23)).apply { rightMargin = Ui.u(12) })
        input = EditText(c).apply {
            typeface = Ui.REGULAR
            setTextSize(TypedValue.COMPLEX_UNIT_PX, Ui.uf(18.5f))
            setTextColor(Ui.TEXT)
            setHintTextColor(Ui.TEXT3)
            hint = tr("Recette, ingrédient… (ex. : poulet, curry)")
            background = null
            setPadding(0, 0, 0, 0)
            setSingleLine()
            imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, st: Int, c1: Int, a1: Int) {}
                override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c1: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    query = s?.toString() ?: ""
                    clear.visibility = if (query.isEmpty()) View.INVISIBLE else View.VISIBLE
                    view.removeCallbacks(runSearch)
                    view.postDelayed(runSearch, 120)
                }
            })
            setOnEditorActionListener { _, _, _ -> a.hideKeyboard(); true }
        }
        field.addView(input, LinearLayout.LayoutParams(0, Ui.MATCH, 1f))
        clear = FrameLayout(c)
        clear.background = Ui.pressable(Ui.round(Ui.SURFACE2, 20f), 20f)
        clear.addView(Icon(c, Icon.Kind.CLOSE, Ui.TEXT2).apply { strokeWidth = 2.3f }, Ui.flp(Ui.u(17), Ui.u(17), Gravity.CENTER))
        clear.isClickable = true
        clear.contentDescription = tr("Effacer")
        clear.tap { input.setText("") }
        clear.visibility = View.INVISIBLE
        field.addView(clear, LinearLayout.LayoutParams(Ui.u(40), Ui.u(40)))
        bar.addView(field, LinearLayout.LayoutParams(0, Ui.u(58), 1f))
        count = Ui.text(c, "", 15.5f, Ui.TEXT2)
        bar.addView(count, Ui.lp(Ui.WRAP, Ui.WRAP, l = 16))
        newButton = Ui.button(c, tr("Nouvelle"), Ui.Style.SECONDARY, Icon.Kind.PLUS, height = 54, textSize = 17f) {
            a.push(RecipeEditScreen(a, RlDraft()))
        }
        if (recipelog) {
            bar.addView(newButton, Ui.lp(Ui.WRAP, Ui.WRAP, l = 14))
            val sync = Ui.button(c, "", Ui.Style.SECONDARY, Icon.Kind.SYNC, height = 54) {
                if (link.linked) link.syncNow() else openLinkSettings()
            }
            sync.contentDescription = tr("Synchroniser")
            bar.addView(sync, Ui.lp(Ui.WRAP, Ui.WRAP, l = 10))
        }
        root.addView(bar)

        val filtres = Ui.horizontal(c)
        if (!favorites) {
            // Une seule entrée « Recettes » dans le menu : la source se choisit ici, la dernière est retenue.
            val sources = listOf(Section.RECIPES to "Lidl", Section.RECIPELOG to tr("RecipeLog"), Section.THERMOMIX to tr("Thermomix"))
            filtres.addView(Ui.segmented(c, sources.map { null to it.second }, sources.indexOfFirst { it.first == section }, height = 42) { i ->
                a.prefs.recipeSource = sources[i].first.name
                a.open(sources[i].first)
            }, Ui.lp(Ui.WRAP, Ui.WRAP, r = 14))
        }
        val scroller = HorizontalScrollView(c).apply { isHorizontalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER }
        chips = Ui.horizontal(c)
        chips.setPadding(0, Ui.u(2), 0, Ui.u(2))
        scroller.addView(chips)
        filtres.addView(scroller, LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
        root.addView(filtres, Ui.lp(t = 12, b = 12))

        val body = FrameLayout(c)
        grid = GridView(c).apply {
            numColumns = 4
            horizontalSpacing = Ui.u(14)
            verticalSpacing = Ui.u(14)
            stretchMode = GridView.STRETCH_COLUMN_WIDTH
            selector = android.graphics.drawable.ColorDrawable(0)
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            setPadding(Ui.u(2), Ui.u(2), Ui.u(2), Ui.u(20))
            clipToPadding = false
            adapter = this@RecipesScreen.adapter
            setOnItemClickListener { _, _, pos, _ ->
                val hit = results.getOrNull(pos) ?: return@setOnItemClickListener
                val r = a.app.recipes.get(hit.entry.id)
                if (r != null) a.push(RecipeScreen(a, r))
            }
            setOnScrollListener(object : AbsListView.OnScrollListener {
                override fun onScrollStateChanged(v: AbsListView?, state: Int) {
                    if (state != AbsListView.OnScrollListener.SCROLL_STATE_IDLE) a.hideKeyboard()
                }
                override fun onScroll(v: AbsListView?, first: Int, visible: Int, total: Int) {}
            })
        }
        body.addView(grid, Ui.flp())
        empty = Ui.vertical(c, Gravity.CENTER)
        empty.addView(Ui.badge(c, Icon.Kind.BOOK, Ui.TEXT3, Ui.SURFACE2, 64))
        emptyText = Ui.text(c, "", 18f, Ui.TEXT2).apply { gravity = Gravity.CENTER; setLineSpacing(0f, 1.22f) }
        empty.addView(emptyText, Ui.lp(Ui.u(600), Ui.WRAP, t = 16))
        linkButton = Ui.button(c, tr("Relier à RecipeLog"), Ui.Style.PRIMARY, Icon.Kind.LINK, height = 56) { openLinkSettings() }
        linkButton.visibility = View.GONE
        empty.addView(linkButton, Ui.lp(Ui.WRAP, Ui.WRAP, t = 18))
        body.addView(empty, Ui.flp())
        attente = Ui.vertical(c, Gravity.CENTER)
        attente.addView(LogoView(c, boucle = true), LinearLayout.LayoutParams(Ui.u(96), Ui.u(96)))
        attente.addView(Ui.text(c, tr("Chargement…"), 18f, Ui.TEXT2), Ui.lp(Ui.WRAP, Ui.WRAP, t = 16))
        attente.visibility = View.GONE
        body.addView(attente, Ui.flp())
        root.addView(body, LinearLayout.LayoutParams(Ui.MATCH, 0, 1f))
        return root
    }

    private fun openLinkSettings() {
        a.open(Section.SETTINGS)
        (a.root(Section.SETTINGS) as? SettingsScreen)?.showRecipeLog()
    }

    /** Donne la main à la recherche (depuis l'accueil). */
    fun focusSearch() {
        focusSearch = true
        if (view.isAttachedToWindow) showKeyboard()
    }

    private fun showKeyboard() {
        focusSearch = false
        view.postDelayed({
            input.requestFocus()
            (c.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(input, InputMethodManager.SHOW_IMPLICIT)
        }, 150)
    }

    private fun buildChips() {
        chips.removeAllViews()
        fun chip(label: String, selected: Boolean, f: RecipeFilter, icon: Icon.Kind? = null) {
            chips.addView(Ui.toggleChip(c, label, selected, icon) { filter = f; buildChips(); search() }, Ui.lp(Ui.WRAP, Ui.WRAP, r = 9))
        }
        if (recipelog) for (d in link.store.drafts()) {
            // Pas encore dans RecipeLog : un appui le rouvre pour l'envoyer.
            chips.addView(Ui.toggleChip(c, tr("Brouillon : %s", d.title.trim().ifEmpty { tr("sans nom") }.take(30)), false, Icon.Kind.WARNING) { a.push(RecipeEditScreen(a, d)) },
                Ui.lp(Ui.WRAP, Ui.WRAP, r = 9))
        }
        chip(tr("Toutes"), filter == base, base)
        if (thermomix) {
            // Recettes écrites, collées ou importées par lien dans l'éditeur, ou venues de fichiers Thermomix.
            chip(tr("Éditeur"), filter.source == app.toque.core.recipes.RecipeSource.USER, base.copy(source = app.toque.core.recipes.RecipeSource.USER), Icon.Kind.BOOK)
            chip(tr("Fichiers Thermomix"), filter.source == app.toque.core.recipes.RecipeSource.IMPORTED, base.copy(source = app.toque.core.recipes.RecipeSource.IMPORTED))
        }
        chip(tr("Favoris"), filter.favoritesOnly, base.copy(favoritesOnly = true), Icon.Kind.STAR)
        chip(tr("30 min max"), filter.maxMinutes == 30, base.copy(maxMinutes = 30), Icon.Kind.CLOCK)
        for (cat in a.app.recipes.index.categories(base).take(30)) chip(cat, filter.category == cat, base.copy(category = cat))
    }

    private fun search() {
        val gen = ++generation
        val q = query
        val f = filter
        val index = a.app.recipes.index
        searchExec.execute {
            // Toutes les recettes, pas les 500 premières : la grille ne crée que les cases visibles.
            val hits = if (q.contains(',')) index.withIngredients(q.split(','), f) else index.search(q, f, limit = Int.MAX_VALUE)
            view.post {
                if (gen != generation) return@post
                results = hits
                adapter.notifyDataSetChanged()
                if (arrivee && hits.isNotEmpty()) { arrivee = false; Anim.cascadeGrille(grid) }
                refreshEmpty()
            }
        }
    }

    private fun refreshEmpty() {
        val repo = a.app.recipes
        val none = repo.loaded && repo.count == 0
        attente.visibility = if (repo.loaded) View.GONE else View.VISIBLE
        val noneHere = recipelog && repo.loaded && repo.index.entries.none { it.id.startsWith(RlRecipes.ID_PREFIX) }
        linkButton.visibility = if (noneHere && !link.linked) View.VISIBLE else View.GONE
        newButton.visibility = if (link.canWrite) View.VISIBLE else View.GONE
        count.text = if (results.isEmpty()) "" else if (results.size == 1) tr("1 recette") else tr("%s recettes", String.format(I18n.locale, "%,d", results.size))
        empty.visibility = if (results.isEmpty() && repo.loaded) View.VISIBLE else View.GONE
        emptyText.text = when {
            noneHere && !link.linked -> tr("Vos recettes du dossier CookLog de RecipeLog s'afficheront ici, même sans Internet.")
            noneHere -> tr("Pas encore de recette dans le dossier CookLog de RecipeLog.")
            none && a.prefs.mode == Prefs.Mode.HARDWARE ->
                tr("Les recettes Lidl apparaîtront après la première synchronisation.\nRéglages › Recettes Lidl › Synchroniser.")
            none -> tr("Les recettes Lidl apparaîtront après la première synchronisation, une fois CookLog installé sur le robot.")
            filter.favoritesOnly && query.isBlank() -> tr("Aucun favori pour l'instant.\nTouchez l'étoile d'une recette pour l'ajouter.")
            else -> tr("Aucune recette ne correspond.\nAstuce : séparez plusieurs ingrédients par des virgules.")
        }
    }

    override fun onShow() {
        buildChips()
        search()
        unsub = a.app.recipes.onChange { buildChips(); search() }
        if (recipelog) unsubLink = link.onChange { a.refreshTitle(); buildChips(); refreshEmpty() }
        if (focusSearch) showKeyboard()
    }

    override fun onHide() {
        unsub?.invoke()
        unsubLink?.invoke()
        unsubLink = null
    }

    /** Appelé quand la page s'ouvre depuis le menu (et non par « retour »). */
    override fun onOpen() {
        arrivee = true
    }

    private val defileur by lazy { app.toque.ui.Defileur(grid) }

    override fun onKnob(delta: Int): Boolean {
        defileur.avancer(delta * Ui.u(120))
        return true
    }

    private companion object {
        /** Un seul fil de recherche partagé par tous les écrans Recettes. */
        val searchExec = Executors.newSingleThreadExecutor()
    }

    private inner class Adapter : BaseAdapter() {
        override fun getCount() = results.size
        override fun getItem(position: Int) = results[position]
        override fun getItemId(position: Int) = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val card = (convertView as? RecipeCard) ?: RecipeCard(c, 104).apply {
                layoutParams = AbsListView.LayoutParams(AbsListView.LayoutParams.MATCH_PARENT, AbsListView.LayoutParams.WRAP_CONTENT)
            }
            val e = results[position].entry
            card.bind(e, a.app.recipes.isFavorite(e.id), a.app.recipes.imageFile(e.image))
            return card
        }
    }
}
