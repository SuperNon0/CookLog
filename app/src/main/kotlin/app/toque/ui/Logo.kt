package app.toque.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.view.View
import android.view.animation.LinearInterpolator
import android.view.animation.PathInterpolator

/**
 * Le logo de Monsieur cuisine, au style des logos de Noë : un carré de la couleur choisie, un petit symbole
 * foncé (la cocotte) et une seule touche claire (la moustache). Dessiné par le code, sur une grille de 100 × 100 :
 * il suit la couleur choisie. Mêmes tracés que logo.svg, logo-anime.svg et res/drawable/ic_launcher.xml.
 */
class LogoDessin(var accent: Ui.Accent = Ui.accent) {
    private class Trace(d: String) {
        val path = tracer(d)
        private val m = PathMeasure(path, false)
        private val bout = Path()
        /** Morceau du tracé entre [de] et [a] (0 à 1), tous contours confondus. */
        fun morceau(de: Float, a: Float): Path {
            bout.rewind()
            m.setPath(path, false)
            do m.getSegment(m.length * de, m.length * a, bout, true) while (m.nextContour())
            return bout
        }
    }

    private val fond = Trace("M23 0 L77 0 C89.7 0 100 10.3 100 23 L100 77 C100 89.7 89.7 100 77 100 L23 100 C10.3 100 0 89.7 0 77 L0 23 C0 10.3 10.3 0 23 0 Z")
    private val encre = listOf(
        Trace("M21 50 L26 50 C28.21 50 30 51.79 30 54 L30 54 C30 56.21 28.21 58 26 58 L21 58 C18.79 58 17 56.21 17 54 L17 54 C17 51.79 18.79 50 21 50 Z"),
        Trace("M74 50 L79 50 C81.21 50 83 51.79 83 54 L83 54 C83 56.21 81.21 58 79 58 L74 58 C71.79 58 70 56.21 70 54 L70 54 C70 51.79 71.79 50 74 50 Z"),
        Trace("M29 46 L71 46 C72.1 46 73 46.9 73 48 L73 63 C73 70.73 66.73 77 59 77 L41 77 C33.27 77 27 70.73 27 63 L27 48 C27 46.9 27.9 46 29 46 Z"),
        Trace("M27 34 L73 34 C75.21 34 77 35.79 77 38 L77 38 C77 40.21 75.21 42 73 42 L27 42 C24.79 42 23 40.21 23 38 L23 38 C23 35.79 24.79 34 27 34 Z"),
        Trace("M48.5 24 L51.5 24 C53.71 24 55.5 25.79 55.5 28 L55.5 29 C55.5 31.21 53.71 33 51.5 33 L48.5 33 C46.29 33 44.5 31.21 44.5 29 L44.5 28 C44.5 25.79 46.29 24 48.5 24 Z"),
    )
    private val moustache = Trace("M50 57.6 C47.6 53.6 41.6 53 38.6 57 C36.8 59.4 34 59.9 31.8 58.2 C32.2 64.2 38.6 67.8 44.6 65.6 C47.2 64.6 49 63 50 61 C51 63 52.8 64.6 55.4 65.6 C61.4 67.8 67.8 64.2 68.2 58.2 C66 59.9 63.2 59.4 61.4 57 C58.4 53 52.4 53.6 50 57.6 Z")
    private val vapeur = listOf(
        Trace("M35 29 C31.5 25.5 38.5 22 35 18.5 C33.6 17 33.8 15.5 35 14"),
        Trace("M65 29 C61.5 25.5 68.5 22 65 18.5 C63.6 17 63.8 15.5 65 14"),
    )
    private val plein = Paint(Paint.ANTI_ALIAS_FLAG)
    private val trait = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }

    /** Le logo fini, dans un carré de [cote] pixels. */
    fun fixe(canvas: Canvas, cote: Float) = image(canvas, cote, -1f)

    /**
     * Une image de la boucle de chargement, [t] de 0 à 1 ([DUREE] ms) : le logo se dessine au trait, se remplit,
     * la vapeur monte, puis il s'efface et recommence. Même déroulé que l'attente des sites (Anim.logo).
     */
    fun image(canvas: Canvas, cote: Float, t: Float) {
        canvas.save()
        canvas.scale(cote / 100f, cote / 100f)
        val n = encre.size + 1
        forme(canvas, fond, accent.vif, 3f, t, 0f, 0.17f, 0.87f)
        for (i in 0 until n) {
            val a = 0.17f + 0.32f * i / n
            val c = 0.8f + 0.05f * (n - 1 - i) / n
            if (i < encre.size) forme(canvas, encre[i], accent.encre, 2f, t, a, a + 0.17f, c)
            else forme(canvas, moustache, CREME, 2f, t, a, a + 0.17f, c)
        }
        if (t >= 0f) for ((i, v) in vapeur.withIndex()) {
            val monte = part(t, 0.56f + 0.03f * i, 0.72f + 0.03f * i)
            val part = part(t, 0.72f + 0.03f * i, 0.84f + 0.03f * i)
            if (monte <= 0f || part >= 1f) continue
            trait.color = accent.encre
            trait.strokeWidth = 4f
            canvas.drawPath(v.morceau(part, monte), trait)
        }
        canvas.restore()
    }

    /** Une forme se trace de [a] à [b], se remplit, puis s'efface à partir de [c]. [t] négatif : forme finie. */
    private fun forme(canvas: Canvas, f: Trace, couleur: Int, largeur: Float, t: Float, a: Float, b: Float, c: Float) {
        if (t < 0f || (t >= b + 0.07f && t <= c)) {
            plein.color = couleur
            canvas.drawPath(f.path, plein)
            return
        }
        val reste = part(t, a, b) * (1f - part(t, c, c + 0.1f))
        if (reste <= 0f) return
        val rempli = ((t - b) / 0.07f).coerceIn(0f, 1f) * (1f - part(t, c, c + 0.1f))
        if (rempli > 0f) {
            plein.color = Ui.withAlpha(couleur, rempli)
            canvas.drawPath(f.path, plein)
        }
        trait.color = couleur
        trait.strokeWidth = largeur
        canvas.drawPath(f.morceau(0f, reste), trait)
    }

    private fun part(t: Float, a: Float, b: Float): Float = COURBE.getInterpolation(((t - a) / (b - a)).coerceIn(0f, 1f))

    companion object {
        const val DUREE = 3600L
        /** Moment de la boucle où le logo est complet, avec sa vapeur (écran d'ouverture). */
        const val COMPLET = 0.735f
        val CREME = 0xFFFBF7EF.toInt()
        private val COURBE = PathInterpolator(0.45f, 0f, 0.3f, 1f)

        /** Lit un tracé écrit avec M, L, C et Z en majuscules (assez pour le logo et les dessins des programmes). */
        internal fun tracer(d: String): Path {
            val p = Path()
            for (m in Regex("([MLCZ])([^MLCZ]*)").findAll(d)) {
                val n = m.groupValues[2].trim().split(Regex("[ ,]+")).filter { it.isNotEmpty() }.map { it.toFloat() }
                when (m.groupValues[1]) {
                    "M" -> p.moveTo(n[0], n[1])
                    "L" -> p.lineTo(n[0], n[1])
                    "C" -> p.cubicTo(n[0], n[1], n[2], n[3], n[4], n[5])
                    else -> p.close()
                }
            }
            return p
        }
    }
}

/**
 * Le logo dans une page. Fixe par défaut ; [boucle] = true : il se dessine sans fin, pour une attente
 * (synchronisation, téléchargement, base absente). S'arrête tout seul quand la vue n'est plus affichée.
 */
class LogoView(c: Context, accent: Ui.Accent = Ui.accent, var boucle: Boolean = false) : View(c) {
    private val logo = LogoDessin(accent)
    private var t = -1f
    private var anim: ValueAnimator? = null
    // isAttachedToWindow est encore vrai pendant onDetachedFromWindow, et isShown ignore la fenêtre : on le note ici.
    private var posee = false
    private var fenetre = false

    private fun regler() {
        val tourne = boucle && posee && fenetre && isShown && !Anim.reduit(context)
        if (tourne == (anim != null)) return
        anim?.cancel()
        anim = null
        t = -1f
        if (tourne) anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = LogoDessin.DUREE
            interpolator = LinearInterpolator()
            repeatCount = ValueAnimator.INFINITE
            addUpdateListener { t = it.animatedValue as Float; invalidate() }
            start()
        }
        invalidate()
    }

    /** Lance ou arrête l'attente ; arrêtée, le logo fini reste affiché. */
    fun attendre(oui: Boolean) {
        boucle = oui
        regler()
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); posee = true; fenetre = windowVisibility == VISIBLE; regler() }
    override fun onDetachedFromWindow() { super.onDetachedFromWindow(); posee = false; regler() }
    override fun onVisibilityChanged(v: View, vis: Int) { super.onVisibilityChanged(v, vis); regler() }
    override fun onWindowVisibilityChanged(vis: Int) { super.onWindowVisibilityChanged(vis); fenetre = vis == VISIBLE; regler() }

    override fun onDraw(canvas: Canvas) {
        val cote = minOf(width, height).toFloat()
        canvas.translate((width - cote) / 2f, (height - cote) / 2f)
        logo.image(canvas, cote, t)
    }
}
