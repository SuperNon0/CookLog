package app.toque.ui

import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import app.toque.Cuisine
import app.toque.core.i18n.I18n
import app.toque.core.i18n.tr
import app.toque.core.recipes.KitchenTimer
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date

/**
 * Écran de veille : l'heure en grand, la date, les minuteurs et l'heure de commencer, sur fond noir et
 * peu lumineux. Le bloc change de place chaque minute pour ne pas marquer l'écran. Noir complet la
 * nuit, ou tout le temps si les réglages le demandent.
 */
class SleepView(private val a: MainActivity) : FrameLayout(a) {
    private val box = Ui.vertical(a, Gravity.CENTER_HORIZONTAL)
    private val clock = Ui.title(a, "", 190f, INK).apply { includeFontPadding = false }
    private val date = Ui.text(a, "", 25f, INK2)
    private val lines = Ui.text(a, "", 24f, INK2).apply { gravity = Gravity.CENTER; setLineSpacing(0f, 1.35f) }

    init {
        setBackgroundColor(Color.BLACK)
        box.addView(clock, Ui.lp(Ui.WRAP, Ui.WRAP))
        box.addView(date, Ui.lp(Ui.WRAP, Ui.WRAP, t = 6))
        box.addView(lines, Ui.lp(Ui.WRAP, Ui.WRAP, t = 26))
        addView(box, Ui.flp(Ui.WRAP, Ui.WRAP, Gravity.CENTER))
    }

    fun refresh(k: Cuisine, now: Calendar = Calendar.getInstance()) {
        val h = now.get(Calendar.HOUR_OF_DAY)
        val timers = k.timers.list
        // La nuit, un minuteur qui tourne laisse l'heure affichée.
        val black = !a.prefs.sleepClock || ((h >= 23 || h < 7) && timers.isEmpty() && !a.hotBowl.hot)
        box.visibility = if (black) View.GONE else View.VISIBLE
        a.window.attributes = a.window.attributes.apply { screenBrightness = if (black) 0f else DIM }
        if (black) return
        clock.text = MainActivity.clock(now.timeInMillis)
        date.text = SimpleDateFormat(tr("EEEE d MMMM"), I18n.locale).format(Date(now.timeInMillis)).replaceFirstChar { it.uppercaseChar() }
        val text = ArrayList<String>()
        if (a.hotBowl.hot) text += tr("Attention, bol chaud")
        for (t in timers) text += t.label + " · " + when (t.state) {
            KitchenTimer.State.PAUSED -> tr("En pause")
            // Rafraîchi toutes les 10 s : des secondes seraient fausses.
            else -> tr("fin à %s", MainActivity.clock(now.timeInMillis + t.remainingMs))
        }
        k.plan?.let { if (!it.told) text += tr("%s : commencer à %s", it.title, MainActivity.clock(it.startAt)) }
        lines.text = text.joinToString("\n")
        lines.visibility = if (text.isEmpty()) View.GONE else View.VISIBLE
        val m = now.get(Calendar.MINUTE)
        box.translationX = Ui.uf(((m * 7) % 11 - 5) * 24f)
        box.translationY = Ui.uf(((m * 5) % 9 - 4) * 12f)
    }

    private companion object {
        const val INK = 0xFFB9B4A8.toInt()
        const val INK2 = 0xFF8A867D.toInt()
        const val DIM = 0.06f
    }
}
