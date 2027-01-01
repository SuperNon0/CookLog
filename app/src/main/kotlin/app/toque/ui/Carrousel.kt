package app.toque.ui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.SparseArray
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

/** Le dessin d'un programme sur son fond teinté, pour une carte : il remplit la largeur, coins du haut arrondis. */
class DessinView(c: Context, cle: String) : View(c) {
    private val dessin = ProgDessin(cle)
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val coins = Path()

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        val r = Ui.uf(Ui.R_CARTE)
        coins.rewind()
        coins.addRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f), Path.Direction.CW)
    }

    override fun onDraw(canvas: Canvas) {
        p.color = ProgDessin.fond
        canvas.drawPath(coins, p)
        val s = height / ProgDessin.HAUTEUR
        canvas.translate((width - ProgDessin.LARGEUR * s) / 2f, 0f)
        canvas.scale(s, s)
        p.color = ProgDessin.halo
        canvas.drawCircle(80f, 52f, 44f, p)
        dessin.dessiner(canvas)
    }
}

/**
 * Un programme à la fois : le dessin choisi en grand, ses deux voisins en petit et pâles. On tourne sans fin,
 * à la molette ([tourner]), en glissant le doigt ou en touchant un voisin. Pendant le mouvement, seules des
 * images déjà dessinées se déplacent, grandissent ou pâlissent : fluide sur le robot.
 */
class Carrousel(c: Context, private val cles: List<String>, private val noms: List<String>, private val change: (Int) -> Unit) : View(c) {
    /** Position continue : un entier quand un programme est posé au milieu. */
    private var pos = 0f
    private var but = 0
    private var anim: ValueAnimator? = null
    val index: Int get() = Math.floorMod(but, cles.size)
    /** Vrai pendant le passage d'un programme à l'autre. */
    val bouge: Boolean get() = anim != null || tire

    private val images = SparseArray<Bitmap>()
    private val rond = Paint(Paint.ANTI_ALIAS_FLAG)
    private val image = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val texte = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Ui.SERIF }
    private val place = RectF()

    private var departX = 0f
    private var departPos = 0f
    private var tire = false
    private val seuil = ViewConfiguration.get(c).scaledTouchSlop

    init { isClickable = true }

    /** Avance de [pas] programmes ; plusieurs crans de suite s'ajoutent, sans attendre la fin du mouvement. */
    fun tourner(pas: Int) = vers(but + pas)

    /** Pose le programme [i] au milieu, sans animation (choisi dans « Tout voir »). */
    fun poser(i: Int) {
        anim?.cancel()
        anim = null
        but = i
        pos = i.toFloat()
        invalidate()
        change(index)
    }

    private fun vers(cible: Int) {
        val avant = index
        but = cible
        anim?.cancel()
        val de = pos
        if (Anim.reduit(context)) pos = but.toFloat()
        else if (de != but.toFloat()) {
            val a = ValueAnimator.ofFloat(0f, 1f).setDuration(480)
            a.interpolator = Anim.DOUX
            a.addUpdateListener { pos = de + (cible - de) * (it.animatedValue as Float); invalidate() }
            a.addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(x: Animator) { if (anim === a) { anim = null; pos = but.toFloat(); invalidate() } }
            })
            anim = a
            a.start()
        }
        invalidate()
        contentDescription = noms[index]
        if (index != avant) change(index)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        anim?.cancel()
        anim = null
        pos = but.toFloat()
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) = images.clear()

    /** Hauteur du nom sous le dessin, et taille de la grille en pixels pour le dessin du milieu. */
    private val bas get() = Ui.uf(58f)
    private val pas get() = (height - bas) / 97f

    /** Le dessin d'un programme, fait une fois ; on garde ceux qui sont proches du milieu. */
    private fun bitmap(i: Int): Bitmap = images[i] ?: run {
        val s = pas
        val b = Bitmap.createBitmap((ProgDessin.LARGEUR * s).toInt().coerceAtLeast(1), (ProgDessin.HAUTEUR * s).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val cv = Canvas(b)
        cv.scale(s, s)
        ProgDessin(cles[i]).dessiner(cv)
        val n = cles.size
        for (k in images.size() - 1 downTo 0) {
            val e = abs(images.keyAt(k) - Math.floorMod(pos.roundToInt(), n))
            if (minOf(e, n - e) > 2) images.removeAt(k)
        }
        images.put(i, b)
        b
    }

    override fun onDraw(canvas: Canvas) {
        if (height <= bas || cles.isEmpty()) return
        val milieu = pos.roundToInt()
        // Le plus proche du milieu par-dessus.
        for (k in listOf(milieu - 2, milieu + 2, milieu - 1, milieu + 1, milieu)) {
            val d = k - pos
            val loin = abs(d)
            if (loin > 1.9f) continue
            val pres = (1f - loin).coerceIn(0f, 1f)
            val taille = 0.42f + 0.58f * pres
            // Les voisins à 1, les suivants sortent de l'écran.
            val x = width / 2f + d * (width / 2f - Ui.uf(88f))
            val opacite = if (loin <= 1f) 0.42f + 0.58f * pres else 0.42f * (1.9f - loin) / 0.9f
            val s = pas * taille
            val cy = (height - bas) * 0.53f - Ui.uf(20f) * (1f - pres)
            if (pres > 0f) {
                rond.color = Ui.withAlpha(ProgDessin.halo, pres)
                canvas.drawCircle(x, cy, 44f * s, rond)
            }
            val i = Math.floorMod(k, cles.size)
            image.alpha = (opacite * 255).toInt()
            place.set(x - 80f * s, cy - 52f * s, x + 80f * s, cy + 48f * s)
            canvas.drawBitmap(bitmap(i), null, place, image)
            texte.color = Ui.withAlpha(Ui.TEXT, opacite)
            texte.textSize = Ui.uf(20f + 22f * pres)
            canvas.drawText(noms[i], x, cy + 48f * s + Ui.uf(24f + 14f * pres), texte)
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { departX = e.x; departPos = pos; parent?.requestDisallowInterceptTouchEvent(true) }
            MotionEvent.ACTION_MOVE -> {
                if (!tire && abs(e.x - departX) > seuil) { tire = true; anim?.cancel(); anim = null }
                if (tire) { pos = departPos - (e.x - departX) / (width / 2f); invalidate() }
            }
            MotionEvent.ACTION_UP -> {
                if (tire) {
                    tire = false
                    val fait = pos - departPos
                    // Un petit geste suffit pour passer au suivant.
                    vers(if (abs(fait) < 0.5f && abs(fait) > 0.12f) (if (fait > 0) floor(departPos).toInt() + 1 else floor(departPos + 0.99f).toInt() - 1) else pos.roundToInt())
                } else {
                    performClick()
                    if (e.x < width * 0.25f) { Ui.tapSound(); tourner(-1) } else if (e.x > width * 0.75f) { Ui.tapSound(); tourner(1) }
                }
            }
            MotionEvent.ACTION_CANCEL -> { if (tire) { tire = false; vers(pos.roundToInt()) } }
        }
        return true
    }

    override fun performClick(): Boolean { super.performClick(); return true }
}

/** Les points sous le programme : combien il y en a, et où l'on est. */
class Points(c: Context, private val n: Int) : View(c) {
    var index = 0
        set(v) { field = v; invalidate() }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(canvas: Canvas) {
        val r = Ui.uf(3f)
        val ecart = Ui.uf(16f)
        var x = (width - (n - 1) * ecart) / 2f
        val y = height / 2f
        for (i in 0 until n) {
            p.color = if (i == index) Ui.ACCENT else Ui.SURFACE3
            val l = if (i == index) Ui.uf(6f) else 0f
            canvas.drawRoundRect(x - r - l, y - r, x + r + l, y + r, r, r, p)
            x += ecart
        }
    }
}
