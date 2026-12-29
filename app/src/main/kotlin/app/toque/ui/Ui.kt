package app.toque.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import app.toque.core.i18n.trKey
import java.util.Calendar

/**
 * Style « Encre » (charte commune des sites de Noë : SuperNon0/site, passerelle/) et utilitaires de mise en page, à l'échelle d'un
 * écran de référence 1024 × 600 (1 unité = 1,25 px sur l'écran 1280 × 800 du Monsieur Cuisine Smart).
 *
 * Les couleurs sont lues au moment où une vue est construite : changer de thème reconstruit l'activité.
 */
object Ui {
    enum class Theme(val key: String) {
        LIGHT("light"), DARK("dark"), AUTO("auto");

        companion object {
            fun of(k: String?) = values().firstOrNull { it.key == k } ?: AUTO
        }
    }

    /** Thème affiché (jamais AUTO). */
    var theme = Theme.DARK
        private set
    val dark: Boolean get() = theme == Theme.DARK

    var BG = 0; private set
    var RAIL = 0; private set
    var SURFACE = 0; private set
    var SURFACE2 = 0; private set
    var SURFACE3 = 0; private set
    /** Bord discret des cartes ([STROKE] : bord visible des boutons et champs). */
    var LINE = 0; private set
    var STROKE = 0; private set
    var TEXT = 0; private set
    var TEXT2 = 0; private set
    var TEXT3 = 0; private set
    var ACCENT = 0; private set
    var ACCENT_SOFT = 0; private set
    var ON_ACCENT = 0; private set
    var COOL = 0; private set
    var COOL_SOFT = 0; private set
    var ON_COOL = 0; private set
    /** Chaleur (60 à 99 °C, préchauffage) : toujours ambre, quelle que soit la couleur choisie. */
    var HEAT = 0; private set
    var HEAT_SOFT = 0; private set
    var OK = 0; private set
    var ON_OK = 0; private set
    var OK_SOFT = 0; private set
    var WARN = 0; private set
    var WARN_SOFT = 0; private set
    var DANGER = 0; private set
    var DANGER_SOFT = 0; private set
    var ON_DANGER = 0; private set
    var SCRIM = 0; private set
    /** Barre de cuisson et messages : toujours foncée, lisible sur les deux thèmes. */
    var DOCK = 0; private set
    var DOCK_TEXT = 0; private set
    var DOCK_TEXT2 = 0; private set
    var DOCK_SURFACE = 0; private set
    var RIPPLE = 0; private set

    /** Ancien nom de [ACCENT_SOFT]. */
    val ACCENT_DIM: Int get() = ACCENT_SOFT

    private fun c(v: Long) = v.toInt()

    /** Les 5 couleurs au choix, comme sur tous les sites de Noë (Encre). Lavande par défaut, jamais de vert. */
    enum class Accent(val key: String, val nom: String, private val sombre: Long, private val encreSombre: Long, private val clair: Long) {
        LAVANDE("lavande", trKey("Lavande"), 0xFFA99BFF, 0xFF120D2E, 0xFF5A48D0),
        OR("or", trKey("Or"), 0xFFE8C547, 0xFF1B1504, 0xFF8A6400),
        AMBRE("ambre", trKey("Ambre"), 0xFFF0A64A, 0xFF1A1206, 0xFF995400),
        CORAIL("corail", trKey("Corail"), 0xFFFF7A59, 0xFF2A0D05, 0xFFB23C1D),
        ROSE("rose", trKey("Rose"), 0xFFF28DBB, 0xFF2A0A1C, 0xFFB8326E);

        /** La couleur sur fond sombre et l'encre posée dessus : aussi celles du logo, dans les deux thèmes. */
        val vif: Int get() = sombre.toInt()
        val encre: Int get() = encreSombre.toInt()
        fun couleur(dark: Boolean): Int = (if (dark) sombre else clair).toInt()
        fun dessus(dark: Boolean): Int = if (dark) encre else Color.WHITE

        companion object {
            fun of(k: String?) = values().firstOrNull { it.key == k } ?: LAVANDE
        }
    }

    /** Couleur choisie : à poser avant [apply] (l'interface se reconstruit, comme pour le thème). */
    var accent = Accent.LAVANDE

    /** Couleurs d'Encre (charte commune) : bleu nuit en sombre, crème et cartes blanches en clair. */
    fun apply(t: Theme) {
        theme = if (t == Theme.AUTO) Theme.DARK else t
        val clair = theme == Theme.LIGHT
        if (clair) {
            BG = c(0xFFF5F3EE); RAIL = c(0xFFFFFFFF); SURFACE = c(0xFFFFFFFF); SURFACE2 = c(0xFFEBE7DE); SURFACE3 = c(0xFFDDD8CC)
            LINE = c(0xFFE7E2D7); STROKE = c(0xFFD5CFC1); TEXT = c(0xFF1B1D22); TEXT2 = c(0xFF454A55); TEXT3 = c(0xFF666B77)
            OK = c(0xFF1B6AA8); WARN = c(0xFF94560A); HEAT = c(0xFF995400); DANGER = c(0xFFBF3F2C); ON_OK = Color.WHITE; ON_DANGER = Color.WHITE
            SCRIM = c(0x6B14120C); DOCK = c(0xFF182131); DOCK_SURFACE = c(0xFF2B3549)
            RIPPLE = c(0x1A1B1D22)
        } else {
            BG = c(0xFF0B0F17); RAIL = c(0xFF0F1520); SURFACE = c(0xFF141B28); SURFACE2 = c(0xFF1E2737); SURFACE3 = c(0xFF2B3549)
            LINE = c(0xFF1E2737); STROKE = c(0xFF2B3549); TEXT = c(0xFFE7EBF3); TEXT2 = c(0xFFAAB3C5); TEXT3 = c(0xFF8A94AA)
            OK = c(0xFF63B3ED); WARN = c(0xFFEFB36B); HEAT = c(0xFFF0A64A); DANGER = c(0xFFEF7D6B); ON_OK = c(0xFF071824); ON_DANGER = c(0xFF2A0D05)
            SCRIM = c(0x9E030509); DOCK = c(0xFF182131); DOCK_SURFACE = c(0xFF2B3549)
            RIPPLE = c(0x26FFFFFF)
        }
        DOCK_TEXT = c(0xFFE7EBF3); DOCK_TEXT2 = c(0xFFAAB3C5)
        ACCENT = accent.couleur(!clair); ON_ACCENT = accent.dessus(!clair)
        // Bleu ciel d'Encre : « réussi » et tout ce qui est froid ou mécanique (vitesse, balance). Aucun vert.
        COOL = OK; ON_COOL = ON_OK
        // Fonds teintés d'Encre : 14 % de la couleur sur la carte.
        ACCENT_SOFT = melange(ACCENT, SURFACE, 0.14f); OK_SOFT = melange(OK, SURFACE, 0.14f); COOL_SOFT = OK_SOFT
        WARN_SOFT = melange(WARN, SURFACE, 0.14f); DANGER_SOFT = melange(DANGER, SURFACE, 0.14f); HEAT_SOFT = melange(HEAT, SURFACE, 0.14f)
    }

    /** [k] de la couleur [a] posé sur [b] (le color-mix d'Encre). */
    fun melange(a: Int, b: Int, k: Float): Int {
        fun ch(s: Int) = Math.round(((a shr s) and 0xFF) * k + ((b shr s) and 0xFF) * (1 - k))
        return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    init {
        apply(Theme.DARK)
    }

    /** Thème à afficher maintenant : en automatique, clair de 7 h à 20 h. */
    fun resolve(pref: Theme, cal: Calendar = Calendar.getInstance()): Theme {
        if (pref != Theme.AUTO) return pref
        val h = cal.get(Calendar.HOUR_OF_DAY)
        return if (h in 7..19) Theme.LIGHT else Theme.DARK
    }

    // Les trois polices d'Encre (licence SIL OFL, voir assets/fonts) : Archivo pour le texte, DM Serif Display
    // pour les titres et les grands chiffres, DM Mono pour les petits libellés en capitales.
    var REGULAR: Typeface = Typeface.create("sans-serif", Typeface.NORMAL); private set
    var MEDIUM: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL); private set
    var BOLD: Typeface = Typeface.create("sans-serif", Typeface.BOLD); private set
    var SERIF: Typeface = Typeface.SERIF; private set
    /** Grands chiffres : DM Serif Display aux chiffres de même largeur, un compte à rebours ne tremble pas. */
    var CHIFFRE: Typeface = Typeface.SERIF; private set
    var MONO: Typeface = Typeface.MONOSPACE; private set

    /** Facteur d'échelle : 1 unité = 1 px sur un écran 1024×600. */
    var scale = 1f

    fun init(widthPx: Int, heightPx: Int) {
        val w = maxOf(widthPx, heightPx)
        val h = minOf(widthPx, heightPx)
        scale = minOf(w / 1024f, h / 600f)
    }

    fun loadFonts(c: Context) {
        fun font(name: String, fallback: Typeface) = try {
            Typeface.createFromAsset(c.assets, "fonts/$name.ttf")
        } catch (_: Exception) {
            fallback
        }
        REGULAR = font("Archivo-Regular", REGULAR)
        MEDIUM = font("Archivo-SemiBold", MEDIUM)
        BOLD = font("Archivo-Bold", BOLD)
        SERIF = font("DMSerifDisplay-Regular", Typeface.SERIF)
        CHIFFRE = font("DMSerifChiffres-Regular", Typeface.SERIF)
        MONO = font("DMMono-Medium", Typeface.MONOSPACE)
    }

    /** Formes d'Encre : cartes 14 px sur les sites, un peu plus ici (l'écran du robot est plus grand). */
    const val R_CARTE = 16f
    const val R_BOUTON = 12f
    const val R_FEUILLE = 22f

    /** Fond d'une carte : plein, avec son trait fin. */
    fun carte(radius: Float = R_CARTE, bord: Int = LINE, largeur: Float = 1f): GradientDrawable = round(SURFACE, radius, bord, largeur)

    /** Fond d'une fenêtre au centre de l'écran. */
    fun feuille(color: Int = SURFACE): GradientDrawable = round(color, R_FEUILLE, STROKE, 1f)

    /** Son d'appui, branché par MainActivity selon les réglages. */
    @JvmStatic
    var tapSound: () -> Unit = {}

    fun u(v: Float): Int = Math.round(v * scale)
    fun u(v: Int): Int = Math.round(v * scale)
    fun uf(v: Float): Float = v * scale

    fun round(color: Int, radius: Float, strokeColor: Int = 0, strokeWidth: Float = 0f): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            setCornerRadius(uf(radius))
            if (strokeWidth > 0) setStroke(u(strokeWidth), strokeColor)
        }

    fun pressable(base: Drawable, radius: Float, ripple: Int = RIPPLE): Drawable =
        RippleDrawable(ColorStateList.valueOf(ripple), base, round(Color.WHITE, radius))

    /** Ombre douce sous une carte, en thème clair seulement (invisible et inutile sur fond sombre). */
    fun lift(v: View, level: Float = 2f) {
        if (!dark) v.elevation = uf(level)
    }

    fun text(c: Context, s: CharSequence = "", size: Float = 18f, color: Int = TEXT, face: Typeface = REGULAR): TextView =
        TextView(c).apply {
            text = s
            setTextSize(TypedValue.COMPLEX_UNIT_PX, uf(size))
            setTextColor(color)
            typeface = face
            includeFontPadding = false
        }

    /** Titre en DM Serif Display. */
    fun title(c: Context, s: CharSequence = "", size: Float = 28f, color: Int = TEXT): TextView =
        text(c, s, size, color, SERIF).apply { includeFontPadding = true }

    /** Petit intitulé en capitales espacées, en DM Mono. */
    fun label(c: Context, s: String, color: Int = TEXT2, size: Float = 13f): TextView =
        text(c, s.uppercase(), size, color, MONO).apply { letterSpacing = 0.08f }

    fun ellipsize(t: TextView, lines: Int = 1): TextView {
        t.maxLines = lines
        t.ellipsize = TextUtils.TruncateAt.END
        return t
    }

    fun vertical(c: Context, gravity: Int = Gravity.START): LinearLayout = LinearLayout(c).apply {
        orientation = LinearLayout.VERTICAL
        setGravity(gravity)
    }

    fun horizontal(c: Context, gravity: Int = Gravity.CENTER_VERTICAL): LinearLayout = LinearLayout(c).apply {
        orientation = LinearLayout.HORIZONTAL
        setGravity(gravity)
    }

    fun lp(w: Int = ViewGroup.LayoutParams.MATCH_PARENT, h: Int = ViewGroup.LayoutParams.WRAP_CONTENT, weight: Float = 0f,
           l: Int = 0, t: Int = 0, r: Int = 0, b: Int = 0): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(w, h, weight).apply { setMargins(u(l), u(t), u(r), u(b)) }

    fun flp(w: Int = ViewGroup.LayoutParams.MATCH_PARENT, h: Int = ViewGroup.LayoutParams.MATCH_PARENT,
            gravity: Int = Gravity.NO_GRAVITY): FrameLayout.LayoutParams = FrameLayout.LayoutParams(w, h, gravity)

    const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

    fun pad(v: View, all: Int): View {
        v.setPadding(u(all), u(all), u(all), u(all))
        return v
    }

    fun pad(v: View, h: Int, vert: Int): View {
        v.setPadding(u(h), u(vert), u(h), u(vert))
        return v
    }

    fun scroll(c: Context, child: View): ScrollView = ScrollView(c).apply {
        isFillViewport = true
        isVerticalScrollBarEnabled = false
        overScrollMode = View.OVER_SCROLL_NEVER
        addView(child)
    }

    fun spacer(c: Context, w: Int = 0, h: Int = 0, weight: Float = 0f): View =
        View(c).apply { layoutParams = LinearLayout.LayoutParams(if (w == 0 && weight > 0) 0 else u(w), u(h), weight) }

    fun divider(c: Context): View = View(c).apply {
        background = ColorDrawable(STROKE)
        layoutParams = LinearLayout.LayoutParams(MATCH, maxOf(1, u(1)))
    }

    enum class Style { PRIMARY, SECONDARY, DANGER, GHOST, COOL, DOCK }

    /** Bouton d'Encre (coins de 12) avec icône facultative ; rond s'il n'a ni texte ni largeur. */
    fun button(c: Context, label: String, style: Style = Style.SECONDARY, icon: Icon.Kind? = null,
               height: Int = 56, textSize: Float = 18f, iconAfter: Boolean = false, onClick: (View) -> Unit): LinearLayout {
        val (bg, fg) = when (style) {
            Style.PRIMARY -> ACCENT to ON_ACCENT
            Style.SECONDARY -> SURFACE2 to TEXT
            Style.DANGER -> DANGER to ON_DANGER
            Style.GHOST -> Color.TRANSPARENT to TEXT
            Style.COOL -> COOL to ON_COOL
            Style.DOCK -> DOCK_SURFACE to DOCK_TEXT
        }
        val row = horizontal(c, Gravity.CENTER)
        row.minimumHeight = u(height)
        row.minimumWidth = u(height)
        row.setPadding(if (label.isEmpty()) 0 else u(20), 0, if (label.isEmpty()) 0 else u(20), 0)
        val base = when (style) {
            Style.GHOST -> round(Color.TRANSPARENT, R_BOUTON, STROKE, 1.5f)
            Style.SECONDARY -> round(bg, R_BOUTON, STROKE, 1f)
            else -> round(bg, R_BOUTON)
        }
        row.background = pressable(base, R_BOUTON)
        val iconView = icon?.let { Icon(c, it, fg) }
        val lpIcon = LinearLayout.LayoutParams(u(textSize * 1.25f), u(textSize * 1.25f))
        if (iconView != null && !iconAfter) {
            row.addView(iconView, lpIcon.apply { if (label.isNotEmpty()) rightMargin = u(8) })
        }
        if (label.isNotEmpty()) row.addView(text(c, label, textSize, fg, MEDIUM))
        if (iconView != null && iconAfter) {
            row.addView(iconView, lpIcon.apply { if (label.isNotEmpty()) leftMargin = u(8) })
        }
        row.isClickable = true
        row.isFocusable = true
        row.contentDescription = label.ifEmpty { icon?.name }
        row.tap { onClick(it) }
        return row
    }

    /** Texte d'un bouton créé par [button]. */
    fun buttonText(b: LinearLayout): TextView? = (0 until b.childCount).map { b.getChildAt(it) }.firstOrNull { it is TextView } as? TextView

    /** Icône d'un bouton créé par [button]. */
    fun buttonIcon(b: LinearLayout): Icon? = (0 until b.childCount).map { b.getChildAt(it) }.firstOrNull { it is Icon } as? Icon

    fun setButtonEnabled(b: View, enabled: Boolean) {
        b.isEnabled = enabled
        b.alpha = if (enabled) 1f else 0.38f
    }

    /** Pastille d'information (point ou icône + texte). */
    fun chip(c: Context, label: String, icon: Icon.Kind? = null, color: Int = TEXT2, bg: Int = SURFACE2, size: Float = 15f): LinearLayout {
        val row = horizontal(c, Gravity.CENTER_VERTICAL)
        row.setPadding(u(11), 0, u(13), 0)
        row.minimumHeight = u(size * 2.15f)
        row.background = round(bg, 40f)
        if (icon != null) row.addView(Icon(c, icon, color), LinearLayout.LayoutParams(u(size * 1.2f), u(size * 1.2f)).apply { rightMargin = u(6) })
        row.addView(text(c, label, size, color, MEDIUM))
        return row
    }

    fun chipText(chip: LinearLayout): TextView = chip.getChildAt(chip.childCount - 1) as TextView

    fun chipIcon(chip: LinearLayout): Icon? = chip.getChildAt(0) as? Icon

    /** Puce sélectionnable (filtres, choix) : pleine quand elle est choisie. */
    fun toggleChip(c: Context, label: String, selected: Boolean, icon: Icon.Kind? = null, onClick: () -> Unit): LinearLayout {
        val fg = if (selected) ON_ACCENT else TEXT2
        val row = horizontal(c, Gravity.CENTER)
        row.setPadding(u(14), 0, u(14), 0)
        row.minimumHeight = u(42)
        row.background = pressable(if (selected) round(ACCENT, 40f) else round(SURFACE, 40f, STROKE, 1.2f), 40f)
        if (icon != null) row.addView(Icon(c, icon, fg), LinearLayout.LayoutParams(u(18), u(18)).apply { rightMargin = u(7) })
        row.addView(text(c, label, 15.5f, fg, MEDIUM).apply { maxLines = 1 })
        row.isClickable = true
        row.tap { onClick() }
        return row
    }

    /** Choix exclusif dans une gouttière (Sens : Normal | Inverse). */
    fun segmented(c: Context, options: List<Pair<Icon.Kind?, String>>, selected: Int, height: Int = 46, onPick: (Int) -> Unit): LinearLayout {
        val box = horizontal(c)
        box.setPadding(u(4), u(4), u(4), u(4))
        box.background = round(if (dark) RAIL else SURFACE2, R_BOUTON + 3f, LINE, 1f)
        val items = ArrayList<LinearLayout>()
        // Le choix s'affiche tout de suite : l'écran n'est pas reconstruit après un appui.
        fun mark(pick: Int) {
            for ((i, b) in items.withIndex()) {
                val on = i == pick
                val fg = if (on) TEXT else TEXT2
                b.background = if (on) round(withAlpha(ACCENT, 0.22f), R_BOUTON, withAlpha(ACCENT, 0.38f), 1f) else pressable(round(0, R_BOUTON), R_BOUTON)
                for (k in 0 until b.childCount) when (val v = b.getChildAt(k)) {
                    is TextView -> v.setTextColor(fg)
                    is Icon -> v.color = fg
                }
            }
        }
        for ((i, o) in options.withIndex()) {
            val b = horizontal(c, Gravity.CENTER)
            b.setPadding(u(16), 0, u(16), 0)
            b.minimumHeight = u(height)
            o.first?.let { b.addView(Icon(c, it, TEXT2), LinearLayout.LayoutParams(u(19), u(19)).apply { if (o.second.isNotEmpty()) rightMargin = u(7) }) }
            if (o.second.isNotEmpty()) b.addView(text(c, o.second, 16f, TEXT2, MEDIUM))
            b.isClickable = true
            b.tap { mark(i); onPick(i) }
            items.add(b)
            box.addView(b, LinearLayout.LayoutParams(WRAP, WRAP).apply { if (i > 0) leftMargin = u(3) })
        }
        mark(selected)
        return box
    }

    fun card(c: Context, radius: Float = R_CARTE, color: Int = SURFACE): LinearLayout = vertical(c).apply {
        background = round(color, radius, LINE, 1f)
        setPadding(u(18), u(16), u(18), u(16))
        lift(this)
    }

    /** Pastille ronde colorée portant une icône (en tête de carte). */
    fun badge(c: Context, icon: Icon.Kind, color: Int = ACCENT, soft: Int = ACCENT_SOFT, size: Int = 46): FrameLayout {
        val f = FrameLayout(c)
        f.background = round(soft, size * 0.36f)
        f.addView(Icon(c, icon, color), flp(u(size * 0.55f), u(size * 0.55f), Gravity.CENTER))
        f.layoutParams = LinearLayout.LayoutParams(u(size), u(size))
        return f
    }

    fun clock(ms: Long): String {
        val s = (ms + 999) / 1000
        return if (s >= 3600) String.format("%d:%02d:%02d", s / 3600, (s / 60) % 60, s % 60)
        else String.format("%02d:%02d", s / 60, s % 60)
    }

    /** Heure de fin estimée (heure courante + [seconds]), au format « HH:mm ». */
    fun endClock(seconds: Int): String {
        val cal = Calendar.getInstance()
        cal.add(Calendar.SECOND, seconds)
        return String.format("%02d:%02d", cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE))
    }

    fun duration(seconds: Int): String = when {
        seconds < 60 -> "$seconds s"
        seconds % 60 == 0 -> "${seconds / 60} min"
        else -> "${seconds / 60} min ${seconds % 60} s"
    }

    /** Durée d'une recette en minutes : « 45 min », « 2 h 10 ». */
    fun minutes(m: Int): String = when {
        m < 60 -> "$m min"
        m % 60 == 0 -> "${m / 60} h"
        else -> String.format("%d h %02d", m / 60, m % 60)
    }

    /** Couleur liée à une température : tiède -> bleu ciel puis orange clair, chaud -> ambre, très chaud -> corail. */
    fun tempColor(c: Int): Int = when {
        c >= 100 -> DANGER
        c >= 60 -> HEAT
        c >= 40 -> WARN
        else -> COOL
    }

    /** Couleur de repli stable pour une vignette de recette sans photo. */
    fun placeholderColors(seed: String): IntArray {
        val palette = if (dark) intArrayOf(
            0xFF2B2A55.toInt(), 0xFF1F3350.toInt(), 0xFF47304A.toInt(), 0xFF4A3A2C.toInt(),
            0xFF352C5C.toInt(), 0xFF253A5C.toInt(), 0xFF4B2F35.toInt(), 0xFF2A3247.toInt(),
        ) else intArrayOf(
            0xFFDCD7F7.toInt(), 0xFFCFE0F0.toInt(), 0xFFF3D6E3.toInt(), 0xFFF2DFC4.toInt(),
            0xFFE4DDF5.toInt(), 0xFFD6E3EE.toInt(), 0xFFF5D9D0.toInt(), 0xFFE6E1D5.toInt(),
        )
        val i = Math.abs(seed.hashCode()) % palette.size
        return intArrayOf(palette[i], palette[(i + 3) % palette.size])
    }

    /** Encre posée sur une vignette sans photo. */
    val placeholderInk: Int get() = if (dark) 0x3DE7EBF3 else 0x4D1B1D22

    fun initials(title: String): String {
        val words = title.split(' ', '-', '\'').filter { it.length > 2 }
        return words.take(2).joinToString("") { it.first().uppercaseChar().toString() }.ifEmpty { title.take(1).uppercase() }
    }

    fun gradient(colors: IntArray, radius: Float): GradientDrawable =
        GradientDrawable(GradientDrawable.Orientation.TL_BR, colors).apply { setCornerRadius(uf(radius)) }

    /** Couleur plus sombre (f < 1) ou plus claire (f > 1). */
    fun shade(color: Int, f: Float): Int {
        val a = Color.alpha(color)
        fun ch(v: Int) = if (f <= 1f) (v * f).toInt().coerceIn(0, 255) else (v + (255 - v) * (f - 1f)).toInt().coerceIn(0, 255)
        return Color.argb(a, ch(Color.red(color)), ch(Color.green(color)), ch(Color.blue(color)))
    }

    /** Luminance relative approximative, 0..1. */
    fun luminance(color: Int): Float = (0.2126f * Color.red(color) + 0.7152f * Color.green(color) + 0.0722f * Color.blue(color)) / 255f

    fun withAlpha(color: Int, alpha: Float): Int = (color and 0x00FFFFFF) or ((alpha * 255).toInt().coerceIn(0, 255) shl 24)
}

/** Comme setOnClickListener, avec le son d'appui et le bouton qui s'enfonce sous le doigt. */
fun View.tap(action: (View) -> Unit) {
    Anim.appui(this)
    setOnClickListener { Ui.tapSound(); action(it) }
}
