package app.elara.tv

import android.app.AlertDialog
import android.content.Context
import android.view.View

/** Small dialogs that work with a remote and follow the app's text direction. */
object Dialogs {
    fun list(ctx: Context, title: String?, items: List<String>, onPick: (Int) -> Unit) {
        val b = AlertDialog.Builder(ctx, android.R.style.Theme_Material_Dialog_Alert)
        if (title != null) b.setTitle(title)
        val d = b.setItems(items.toTypedArray()) { _, i -> onPick(i) }.create()
        d.window?.decorView?.layoutDirection = if (L.rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        d.show()
    }

    /** Pick the quality of a merged channel, or leave it on Auto (best picture, steps down when the stream struggles). */
    fun quality(ctx: Context, pl: Playlist, row: Row, onChanged: () -> Unit) {
        val cur = row.pick(pl.id)
        val auto = Prefs.qualityAuto(pl.id, row.key)
        val labels = ArrayList<String>()
        labels.add((if (auto) "* " else "   ") + L.t("quality.auto"))
        for (v in row.variants) {
            val mark = if (!auto && v.item.id == cur.item.id) "* " else "   "
            labels.add(mark + v.label + (if (v.hevc) "  (H.265)" else ""))
        }
        list(ctx, L.t("quality.pick"), labels) { i ->
            if (i == 0) {
                Prefs.setQualityAuto(pl.id, row.key, true)
                Prefs.setQuality(pl.id, row.key, "")
            } else {
                Prefs.setQualityAuto(pl.id, row.key, false)
                Prefs.setQuality(pl.id, row.key, row.variants[i - 1].item.id)
            }
            onChanged()
        }
    }
}
