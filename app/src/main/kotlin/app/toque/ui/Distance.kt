package app.toque.ui

import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import app.toque.Sounds
import app.toque.core.cooking.JobOrigin
import app.toque.core.i18n.tr
import app.toque.core.machine.Verdict
import app.toque.core.recipelog.RlGuard
import app.toque.core.recipelog.RlOrder
import app.toque.core.recipelog.RlResult
import app.toque.core.recipelog.RlSession
import app.toque.core.recipes.Recipe
import app.toque.core.recipes.RecipeCodec
import app.toque.core.recipes.Scaling
import app.toque.core.recipes.StepMachine
import app.toque.core.recipes.StepProgram
import app.toque.recipes.RecipeLogLink
import app.toque.ui.screens.CookScreen

/**
 * Contrôle à distance, côté écran : la demande à accepter devant le robot, le bandeau, et le compte à
 * rebours sonore de 10 s avant tout démarrage. Les garde-fous ([RlGuard]) sont relus chaque seconde :
 * couvercle ouvert ou bol retiré pendant le compte, rien ne part.
 */
class Distance(private val a: MainActivity) : RecipeLogLink.RemoteUi {
    private val session: RlSession get() = a.app.recipeLog.session

    /** Bandeau permanent, au-dessus de la page. */
    val banner: LinearLayout = Ui.horizontal(a)
    private val bannerText = Ui.text(a, "", 16f, Ui.TEXT, Ui.MEDIUM)

    /** Fenêtre de la demande ou du compte à rebours, par-dessus tout le reste ; [end] la ferme avec sa réponse. */
    private var layer: View? = null
    private var end: ((RlResult) -> Unit)? = null
    private var tick: Runnable? = null
    private var counting = false

    init {
        banner.setPadding(Ui.u(18), Ui.u(5), Ui.u(8), Ui.u(5))
        banner.background = Ui.round(Ui.WARN_SOFT, Ui.R_BOUTON, Ui.WARN, 1f)
        banner.addView(Icon(a, Icon.Kind.LINK, Ui.WARN), LinearLayout.LayoutParams(Ui.u(20), Ui.u(20)).apply { rightMargin = Ui.u(12) })
        banner.addView(bannerText, LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
        banner.addView(Ui.button(a, tr("Couper"), Ui.Style.SECONDARY, height = 40, textSize = 16f) { a.app.recipeLog.endRemote() })
        refresh()
    }

    val shown: Boolean get() = layer != null

    /** Appelé quatre fois par seconde. */
    fun refresh() {
        val left = session.leftMin
        val want = if (left > 0) View.VISIBLE else View.GONE
        if (banner.visibility != want) banner.visibility = want
        val t = tr("Contrôle à distance · reste %d min", left)
        if (left > 0 && bannerText.text.toString() != t) bannerText.text = t
    }

    private fun audible() = a.prefs.sound && a.sounds.volume > 0

    // ------------------------------------------------------------------ ordres

    override fun order(o: RlOrder, recipe: Recipe?, leftMs: Long, done: (RlResult) -> Unit) {
        when (o.type) {
            "demander_distance" -> ask(leftMs, done)
            "lancer" -> launch(o, recipe, done)
            "reprendre" -> resume(done)
            "veille" -> standby(done)
            else -> done(RlResult.refused(tr("Cette version de CookLog ne sait pas faire cela à distance.")))
        }
    }

    /** Toujours permise : moteur et chauffe coupés d'abord, puis l'écran quand la machine est vraiment arrêtée. */
    private fun standby(done: (RlResult) -> Unit) {
        cancel(tr("Arrêté depuis RecipeLog"))
        // Toujours envoyé, même si l'écran se croit au repos : un départ peut être plus récent que le dernier état reçu.
        a.machine.stop { v ->
            done(if (v.ok) RlResult.OK else RlResult.refused(v.message))
            if (v.ok) sleepWhenStopped(20)
        }
    }

    private fun sleepWhenStopped(tries: Int) {
        if (!a.snapshot.busy) a.sleepScreen()
        else if (tries > 0) banner.postDelayed({ sleepWhenStopped(tries - 1) }, 500)
    }

    override fun notice(text: String, problem: Boolean) {
        a.wakeScreen("RecipeLog")
        a.toast(text, if (problem) Ui.WARN else Ui.OK)
    }

    private fun ask(leftMs: Long, done: (RlResult) -> Unit) {
        if (session.active) { session.use(); done(RlResult.OK); return }
        if (shown) { done(RlResult.refused(tr("Le robot attend déjà une réponse."))); return }
        val card = card(Icon.Kind.LINK, tr("Contrôle à distance ?"),
            tr("RecipeLog demande à lancer et reprendre des programmes à distance pendant 1 h. Un compte à rebours de 10 s s'entend avant chaque départ, et le bandeau permet de couper à tout moment."))
        val row = Ui.horizontal(a, Gravity.END or Gravity.CENTER_VERTICAL)
        row.addView(Ui.button(a, tr("Refuser"), Ui.Style.GHOST, height = 60) { close(RlResult.refused(tr("Refusé sur le robot"))) })
        row.addView(Ui.button(a, tr("Accepter"), Ui.Style.PRIMARY, Icon.Kind.CHECK, height = 60) {
            a.app.recipeLog.startRemote()
            close(RlResult.OK)
        }, Ui.lp(Ui.WRAP, Ui.WRAP, l = 12))
        card.addView(row, Ui.lp(t = 24))
        open(card, done)
        val until = android.os.SystemClock.elapsedRealtime() + leftMs
        every(1_000) { n ->
            if (android.os.SystemClock.elapsedRealtime() >= until) close(RlResult.EXPIRED)
            else if (n % 10 == 0) a.sound(Sounds.Kind.ALERT)
        }
    }

    private fun launch(o: RlOrder, recipe: Recipe?, done: (RlResult) -> Unit) {
        fun no(why: String) = done(RlResult.refused(why))
        val m: StepMachine
        var index = -1
        if (o.recipe.isNotEmpty()) {
            if (recipe == null) return no(tr("Recette introuvable sur le robot."))
            index = recipe.steps.indexOfFirst { it.ref == o.step }
            if (index < 0) return no(tr("Étape %s introuvable sur le robot.", o.step))
            m = recipe.steps[index].machine ?: return no(tr("Cette étape n'a pas de programme à lancer."))
        } else m = o.machine?.let { RecipeCodec.parseMachine(it) } ?: return no(tr("Programme inconnu de cette version de CookLog."))
        val name = m.program.smart?.label ?: if (m.program == StepProgram.MANUAL) tr("Cuisson manuelle") else m.program.kind.label
        val title = if (recipe == null) name else tr("Étape %d · %s", index + 1, recipe.title)
        val check = { RlGuard.launch(a.snapshot, m, audible()) }
        countdown(title, m.summary, check, done) { finish ->
            val job = m.toJob(title) ?: return@countdown finish(Verdict.refuse("remote", tr("Programme inconnu de cette version de CookLog.")))
            val factor = Scaling.clamp(o.multiplier)
            val origin = if (recipe == null) null else JobOrigin(recipe.id, index, 1, factor)
            a.app.launchedProgram = if (job.smartProgram.isEmpty()) null else job.label to job.smartProgram
            // Contenu chaud : pas de confirmation possible à distance, le pilote refuse.
            a.machine.start(job) { v ->
                if (v.ok) {
                    a.app.cuisine.started(job, origin)
                    if (recipe != null && origin != null) {
                        a.closeOverlay()
                        val cook = CookScreen(a, recipe, index, factor)
                        if ((a.current as? CookScreen)?.recipe?.id == recipe.id) a.replace(cook) else a.push(cook)
                        cook.adopt(origin)
                    }
                }
                finish(v)
            }
        }
    }

    private fun resume(done: (RlResult) -> Unit) =
        countdown(tr("Reprise : %s", a.snapshot.jobLabel), "", { RlGuard.resume(a.snapshot, audible()) }, done) { finish -> a.machine.resume(false, finish) }

    /** 10 s qui s'entendent, annulables ici ; [check] avant, pendant et juste avant de partir. */
    private fun countdown(title: String, what: String, check: () -> String?, done: (RlResult) -> Unit, go: ((Verdict) -> Unit) -> Unit) {
        fun problem(): String? = if (!session.active) tr("Le contrôle à distance n'est pas activé sur le robot.") else check()
        problem()?.let { done(RlResult.refused(it)); return }
        if (shown) { done(RlResult.refused(tr("Le robot attend déjà une réponse."))); return }
        val card = card(Icon.Kind.PLAY, tr("Départ à distance"), listOf(title, what).filter { it.isNotEmpty() }.joinToString("\n"))
        val number: TextView = Ui.text(a, "${RlSession.COUNTDOWN_S}", 96f, Ui.WARN, Ui.CHIFFRE).apply { gravity = Gravity.CENTER }
        card.addView(number, Ui.lp(t = 4))
        card.addView(Ui.text(a, tr("Éloignez les mains du bol."), 17f, Ui.TEXT2).apply { gravity = Gravity.CENTER })
        card.addView(Ui.button(a, tr("Annuler"), Ui.Style.DANGER, Icon.Kind.CLOSE, height = 76, textSize = 24f) { cancel() }, Ui.lp(t = 18))
        open(card, done)
        counting = true
        every(1_000) { n ->
            val why = problem()
            val left = RlSession.COUNTDOWN_S - n
            when {
                why != null -> close(RlResult.refused(why))
                left > 0 -> {
                    number.text = "$left"
                    if (n % 2 == 0) a.sound(Sounds.Kind.ALERT)
                }
                else -> {
                    val answer = end
                    end = null
                    close(null)
                    go { v -> answer?.invoke(if (v.ok) RlResult.OK else RlResult.refused(v.message)) }
                }
            }
        }
    }

    // ------------------------------------------------------------------ fenêtre

    override fun cancel(why: String?) {
        if (shown) close(RlResult.refused(why ?: tr("Annulé sur le robot")))
    }

    /** Appui sur la molette pendant le compte à rebours : on annule. Rien d'autre n'écoute la molette d'ici là. */
    fun onKnobPress(): Boolean {
        if (!shown) return false
        if (counting) cancel()
        return true
    }

    private fun card(icon: Icon.Kind, title: String, text: String): LinearLayout {
        val card = Ui.vertical(a)
        card.background = Ui.feuille()
        card.setPadding(Ui.u(28), Ui.u(24), Ui.u(28), Ui.u(24))
        val head = Ui.horizontal(a)
        head.addView(Ui.badge(a, icon, Ui.WARN, Ui.WARN_SOFT, 44), LinearLayout.LayoutParams(Ui.u(44), Ui.u(44)).apply { rightMargin = Ui.u(14) })
        head.addView(Ui.title(a, title, 26f), LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
        card.addView(head)
        card.addView(Ui.text(a, text, 18f, Ui.TEXT2).apply { setLineSpacing(0f, 1.2f) }, Ui.lp(t = 14))
        return card
    }

    private fun open(card: View, done: (RlResult) -> Unit) {
        a.wakeScreen("RecipeLog")
        a.hideKeyboard()
        val back = FrameLayout(a)
        back.setBackgroundColor(Ui.SCRIM)
        back.isClickable = true
        back.elevation = Ui.uf(30f)
        back.addView(card, Ui.flp(Ui.u(640), Ui.WRAP, Gravity.CENTER))
        a.addLayer(back)
        layer = back
        end = done
        Anim.arriver(card)
    }

    private fun close(r: RlResult?) {
        tick?.let { layer?.removeCallbacks(it) }
        tick = null
        counting = false
        layer?.let { a.removeLayer(it) }
        layer = null
        val answer = end
        end = null
        if (r != null) answer?.invoke(r)
        refresh()
    }

    private fun every(ms: Long, block: (Int) -> Unit) {
        val at = layer ?: return
        var n = 0
        val r = object : Runnable {
            override fun run() {
                if (layer !== at) return
                at.postDelayed(this, ms)
                block(n++)
            }
        }
        tick = r
        r.run()
    }
}
