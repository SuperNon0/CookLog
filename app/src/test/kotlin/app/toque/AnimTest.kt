package app.toque

import android.animation.ValueAnimator
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import app.toque.ui.Anim
import app.toque.ui.LogoView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import java.time.Duration

/** Chaque animation commune tourne pour de vrai jusqu'au bout, et l'attente s'arrête quand on ne la voit plus. */
class AnimTest : Captures() {
    private fun ecran(): FrameLayout {
        val a = activity { p -> p.theme = "dark"; p.language = "fr"; p.robot = "smart" }
        return FrameLayout(a).also { a.addContentView(it, FrameLayout.LayoutParams(400, 400)) }
    }

    private fun avance(ms: Long) = shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    private fun tourne(v: LogoView) = LogoView::class.java.getDeclaredField("anim").run { isAccessible = true; get(v) as ValueAnimator? }

    @Test
    fun compter() {
        val t = TextView(ecran().context)
        Anim.compter(t, 5)
        Anim.compter(t, 1872) { "$it" }
        avance(2000)
        assertEquals("1872", t.text.toString())
    }

    @Test
    fun retourAuRepos() {
        val e = ecran()
        repeat(3) { e.addView(View(e.context), 50, 50) }
        val v = e.getChildAt(0)
        for (f in listOf<(View) -> Unit>(Anim::secouer, Anim::sonner, Anim::gonfler, Anim::arriver, Anim::appui,
            { Anim.page(it, 1) }, { Anim.page(it, 0) }, { Anim.cascade(e) })) {
            f(v)
            avance(3000)
            for (x in listOf(v.translationX, v.translationY, v.rotation, v.scaleX - 1, v.scaleY - 1, v.alpha - 1)) assertEquals(0f, x, 0.001f)
        }
    }

    @Test
    fun attenteArreteeHorsEcran() {
        val e = ecran()
        val v = LogoView(e.context, boucle = true)
        e.addView(v, 96, 96)
        avance(100)
        assertNotNull(tourne(v))
        e.removeView(v)
        assertNull("retiré de l'écran", tourne(v))
        e.addView(v, 96, 96)
        avance(100)
        assertNotNull("remis", tourne(v))
        v.dispatchWindowVisibilityChanged(View.GONE)
        assertNull("fenêtre cachée", tourne(v))
        v.dispatchWindowVisibilityChanged(View.VISIBLE)
        assertNotNull("fenêtre revenue", tourne(v))
        e.visibility = View.GONE
        assertNull("parent caché", tourne(v))
        e.visibility = View.VISIBLE
        v.attendre(false)
        assertNull("fini", tourne(v))
    }
}
