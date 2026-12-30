package app.toque.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.SparseArray
import android.widget.ImageView
import java.util.concurrent.Executors

/**
 * Images des programmes (res/drawable-nodpi, dessinées par outils/images-programmes/dessiner.py).
 * Lues hors du fil d'affichage ; les vignettes de la grille sont lues à demi-taille et gardées.
 */
object ProgImages {
    private val fil = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val vignettes = SparseArray<Bitmap>()

    fun poser(v: ImageView, res: Int, vignette: Boolean) {
        val garde = vignettes[res]
        // La vignette sert d'image d'attente à la grande : la page s'ouvre sans trou.
        if (garde != null) v.setImageBitmap(garde)
        if (vignette && garde != null) return
        val r = v.context.applicationContext.resources
        fil.execute {
            val o = BitmapFactory.Options().apply {
                inSampleSize = if (vignette) 2 else 1
                inPreferredConfig = Bitmap.Config.RGB_565
                inScaled = false
            }
            val b = try { BitmapFactory.decodeResource(r, res, o) } catch (_: Throwable) { null } ?: return@execute
            main.post {
                if (vignette) vignettes.put(res, b)
                v.setImageBitmap(b)
                if (garde == null) { v.alpha = 0f; v.animate().alpha(1f).setDuration(220).start() }
            }
        }
    }

    fun vue(c: Context): ImageView = ImageView(c).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
}
