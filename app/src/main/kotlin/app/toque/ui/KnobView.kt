package app.toque.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin

/**
 * La molette du robot, dessinée : elle tourne d'un cran quand la vraie tourne d'un cran, laisse une traînée
 * qui s'allonge avec la vitesse, et s'enfonce quand on appuie. Au repos, rien ne se redessine.
 */
class KnobView(c: Context) : View(c) {
    /** Couleur de l'anneau. */
    var ring: Int = Ui.ACCENT
        set(v) { if (field != v) { field = v; invalidate() } }

    /** Position voulue et position montrée, en crans ; la seconde rejoint la première. */
    private var target = 0
    private var shown = 0f
    private var trail = 0f
    private var down = 0f
    private var lastFrame = 0L
    private var pressAnim: ValueAnimator? = null
    val position: Int get() = target

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Ui.CHIFFRE }
    private val r = RectF()

    fun turn(steps: Int) {
        target += steps
        trail = (trail + steps * 9f).coerceIn(-300f, 300f)
        if (Anim.reduit(context)) { shown = target.toFloat(); trail = 0f }
        lastFrame = 0L
        invalidate()
    }

    fun press() {
        pressAnim?.cancel()
        pressAnim = ValueAnimator.ofFloat(1f, 0f).setDuration(420).apply {
            interpolator = Anim.DOUX
            addUpdateListener { down = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        pressAnim?.cancel()
        down = 0f
        shown = target.toFloat()
        trail = 0f
    }

    override fun onDraw(canvas: Canvas) {
        val now = android.os.SystemClock.uptimeMillis()
        val dt = (if (lastFrame == 0L) 16L else now - lastFrame).coerceIn(1, 100) / 1000f
        lastFrame = now
        shown += (target - shown) * (1f - exp(-dt / 0.055f))
        trail *= exp(-dt / 0.28f)
        val moving = abs(target - shown) > 0.01f || abs(trail) > 1f
        if (!moving) { shown = target.toFloat(); trail = 0f }

        val cx = width / 2f
        val cy = height / 2f
        val rad = min(width, height) / 2f - Ui.uf(12f)
        val angle = shown * STEP - 90f

        // Les crans autour, allumés près du repère.
        for (i in 0 until STEPS) {
            val at = i * STEP - 90f
            val gap = abs(((at - angle) % 360f + 540f) % 360f - 180f)
            val near = (1f - gap / 26f).coerceIn(0f, 1f)
            val t = at * PI.toFloat() / 180f
            line.color = if (near > 0f) Ui.melange(ring, Ui.SURFACE3, near) else Ui.SURFACE3
            line.strokeWidth = Ui.uf(3f + 2f * near)
            val inner = rad - Ui.uf(15f + 7f * near)
            canvas.drawLine(cx + cos(t) * inner, cy + sin(t) * inner, cx + cos(t) * rad, cy + sin(t) * rad, line)
        }

        // L'anneau lumineux et la traînée du mouvement.
        val rr = rad - Ui.uf(44f)
        r.set(cx - rr, cy - rr, cx + rr, cy + rr)
        line.strokeWidth = Ui.uf(12f)
        line.color = Ui.withAlpha(ring, 0.22f)
        canvas.drawCircle(cx, cy, rr, line)
        if (trail != 0f) {
            line.color = ring
            canvas.drawArc(r, angle, -trail, false, line)
        }

        // Le bouton : il rentre un peu quand on appuie.
        val body = (rr - Ui.uf(22f)) * (1f - 0.055f * down)
        p.color = Ui.withAlpha(0xFF000000.toInt(), if (Ui.dark) 0.35f else 0.10f)
        canvas.drawCircle(cx, cy + Ui.uf(7f) * (1f - down), body, p)
        p.color = Ui.SURFACE
        canvas.drawCircle(cx, cy, body, p)
        line.strokeWidth = Ui.uf(1.5f)
        line.color = Ui.STROKE
        canvas.drawCircle(cx, cy, body, line)
        if (down > 0f) {
            p.color = Ui.withAlpha(ring, 0.25f * down)
            canvas.drawCircle(cx, cy, body, p)
        }
        val a = angle * PI.toFloat() / 180f
        p.color = ring
        canvas.drawCircle(cx + cos(a) * (body - Ui.uf(24f)), cy + sin(a) * (body - Ui.uf(24f)), Ui.uf(9f), p)

        text.color = Ui.TEXT
        text.textSize = body * 0.62f
        val s = if (target > 0) "+$target" else "$target"
        if (s.length > 3) text.textSize = body * 1.8f / s.length
        canvas.drawText(s, cx, cy - (text.ascent() + text.descent()) / 2f, text)
        if (moving) postInvalidateOnAnimation()
    }

    private companion object {
        const val STEPS = 30
        const val STEP = 360f / STEPS
    }
}
