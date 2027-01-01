package app.toque.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.max

/**
 * Animation d'ouverture : le logo se dessine sur le bleu nuit d'Encre, la vapeur monte, puis le nom de l'appli
 * arrive. 1,6 s, puis 0,5 s d'arrêt et tout s'efface en 0,3 s. Un appui la passe.
 */
class SplashView(c: Context, private val onDone: () -> Unit) : View(c) {
    private var t = 0f
    private var finished = false
    private val logo = LogoDessin()
    private val nom = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Ui.SERIF; textAlign = Paint.Align.CENTER }
    private val titre = try { c.applicationInfo.loadLabel(c.packageManager).toString() } catch (_: Exception) { "" }
    private var anim: ValueAnimator? = null

    init {
        setBackgroundColor(FOND)
        isClickable = true
        setOnClickListener { finish() }
    }

    fun start() {
        if (finished) return
        anim = ValueAnimator.ofFloat(0f, TOTAL).apply {
            duration = (TOTAL * 1000).toLong()
            interpolator = LinearInterpolator()
            addUpdateListener {
                t = it.animatedValue as Float
                alpha = if (t > TOTAL - FADE) max(0f, (TOTAL - t) / FADE) else 1f
                invalidate()
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) = finish()
            })
            start()
        }
    }

    private fun finish() {
        if (finished) return
        finished = true
        anim?.removeAllUpdateListeners()
        anim?.cancel()
        onDone()
    }

    override fun onDraw(canvas: Canvas) {
        val h = height.toFloat()
        val cote = h * 0.32f
        canvas.save()
        canvas.translate((width - cote) / 2f, h * 0.2f)
        logo.image(canvas, cote, (t / INTRO).coerceAtMost(1f) * LogoDessin.COMPLET)
        canvas.restore()
        val k = Anim.SORTIE.getInterpolation(((t - 0.75f) / 0.6f).coerceIn(0f, 1f))
        if (k <= 0f) return
        nom.textSize = h * 0.095f
        nom.color = Ui.withAlpha(TEXTE, k)
        canvas.drawText(titre, width / 2f, h * 0.68f + (1 - k) * h * 0.03f, nom)
    }

    private companion object {
        const val INTRO = 1.6f
        const val TOTAL = 2.4f
        const val FADE = 0.3f
        // Toujours le sombre d'Encre : l'ouverture ne suit pas le thème.
        val FOND = 0xFF0B0F17.toInt()
        val TEXTE = 0xFFE7EBF3.toInt()
    }
}
