package app.elara.tv

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView

/**
 * Sizes are written in "design units" for a 1280-wide screen and scaled to the real resolution, so the
 * interface looks the same on a 720p, 1080p or 4K TV regardless of what density the box reports.
 */
object U {
    var unit = 1f
    fun init(a: Activity) {
        val m = a.resources.displayMetrics
        unit = maxOf(m.widthPixels, m.heightPixels) / 1280f
    }

    fun px(v: Number): Int = (v.toFloat() * unit + 0.5f).toInt()
}

fun u(v: Number): Int = U.px(v)

fun rr(color: Int, radius: Number, stroke: Number = 0, strokeColor: Int = 0): GradientDrawable {
    val g = GradientDrawable()
    g.setColor(color)
    g.cornerRadius = u(radius).toFloat()
    if (stroke.toFloat() > 0) g.setStroke(u(stroke), strokeColor)
    return g
}

fun gradient(c1: Int, c2: Int, radius: Number): GradientDrawable {
    val g = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(c1, c2))
    g.cornerRadius = u(radius).toFloat()
    return g
}

/** A frosted panel: see-through, with a light top edge and a hairline border. */
fun glass(radius: Number, strong: Boolean = false): GradientDrawable {
    val base = if (strong) C.SURFACE2 else C.SURFACE
    val top = Color.argb(minOf(255, Color.alpha(base) + 14), 255, 255, 255)
    val g = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(top, base))
    g.cornerRadius = u(radius).toFloat()
    g.setStroke(maxOf(1, u(1)), C.STROKE)
    return g
}

/** The same panel when the remote is on it: brighter, with a clear ring. */
fun glassFocus(radius: Number): GradientDrawable {
    val g = GradientDrawable()
    g.setColor(C.FOCUS_FILL)
    g.cornerRadius = u(radius).toFloat()
    g.setStroke(maxOf(2, u(2)), 0x99FFFFFF.toInt())
    return g
}

/** Clips a view to rounded corners (works from Android 5). */
fun View.roundClip(radius: Number) {
    val r = u(radius).toFloat()
    outlineProvider = object : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) {
            outline.setRoundRect(0, 0, view.width, view.height, r)
        }
    }
    clipToOutline = true
}

fun label(ctx: Context, text: CharSequence, size: Number, color: Int = C.TEXT, bold: Boolean = false): TextView {
    val t = TextView(ctx)
    t.text = text
    t.setTextSize(TypedValue.COMPLEX_UNIT_PX, u(size).toFloat())
    t.setTextColor(color)
    t.includeFontPadding = false
    t.typeface = if (bold) Typeface.create("sans-serif-medium", Typeface.NORMAL) else Typeface.DEFAULT
    t.textAlignment = View.TEXT_ALIGNMENT_VIEW_START
    return t
}

/** Lifts a view when it gets focus: the signature tvOS motion. */
fun View.liftOnFocus(scale: Float = 1.06f, extra: ((Boolean) -> Unit)? = null) {
    isFocusable = true
    setOnFocusChangeListener { v, has ->
        v.animate().scaleX(if (has) scale else 1f).scaleY(if (has) scale else 1f)
            .translationZ(if (has) u(14).toFloat() else 0f).setDuration(170)
            .setInterpolator(android.view.animation.DecelerateInterpolator(1.4f)).start()
        extra?.invoke(has)
    }
}

fun lp(w: Int, h: Int) = LinearLayout.LayoutParams(w, h)

fun LinearLayout.LayoutParams.m(l: Number = 0, t: Number = 0, r: Number = 0, b: Number = 0): LinearLayout.LayoutParams {
    setMargins(u(l), u(t), u(r), u(b))
    return this
}

fun spacer(ctx: Context, h: Number): View {
    val v = View(ctx)
    v.layoutParams = LinearLayout.LayoutParams(1, u(h))
    return v
}

/** Something in the navigation that can show "this is the open page". */
interface Selectable { var selectedLook: Boolean }

/** A rounded button: grey at rest, white with dark text when focused. */
class Pill(ctx: Context, text: String, private val primary: Boolean = false, size: Number = 20) : TextView(ctx), Selectable {
    override var selectedLook = false
        set(v) { field = v; paint(hasFocus()) }

    init {
        setTextSize(TypedValue.COMPLEX_UNIT_PX, u(size).toFloat())
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        includeFontPadding = false
        gravity = Gravity.CENTER
        setPadding(u(26), u(13), u(26), u(13))
        this.text = text
        isClickable = true
        liftOnFocus(1.07f) { paint(it) }
        paint(false)
    }

    private fun paint(focused: Boolean) {
        when {
            focused -> { background = glassFocus(40); setTextColor(C.TEXT) }
            primary -> { background = glass(40, true); setTextColor(C.TEXT) }
            selectedLook -> { background = rr((C.ACCENT and 0x00FFFFFF) or 0x40000000, 40, 1, C.STROKE); setTextColor(C.TEXT) }
            else -> { background = rr(Color.TRANSPARENT, 40); setTextColor(C.MUTED) }
        }
    }
}

/** A row of the sidebar (Apple style): icon and name; the open page is filled with the accent colour. */
class NavRow(ctx: Context, iconKind: Int, text: String) : LinearLayout(ctx), Selectable {
    private val ic = IconView(ctx, iconKind, C.MUTED)
    private val t = label(ctx, text, 20, C.MUTED, true)
    override var selectedLook = false
        set(v) { field = v; paint(hasFocus()) }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(u(16), 0, u(16), 0)
        addView(ic, LinearLayout.LayoutParams(u(26), u(26)).also { it.setMargins(0, 0, u(14), 0) })
        addView(t)
        isClickable = true
        liftOnFocus(1.03f) { paint(it) }
        paint(false)
    }

    private fun paint(f: Boolean) {
        when {
            f -> { background = glassFocus(12); t.setTextColor(C.TEXT); ic.set(ic.kind, C.TEXT) }
            selectedLook -> { background = rr((C.ACCENT and 0x00FFFFFF) or 0xB8000000.toInt(), 12); t.setTextColor(0xFFFFFFFF.toInt()); ic.set(ic.kind, 0xFFFFFFFF.toInt()) }
            else -> { background = rr(Color.TRANSPARENT, 12); t.setTextColor(C.MUTED); ic.set(ic.kind, C.MUTED) }
        }
    }
}

/** Vector-style icons drawn with a Canvas, so nothing depends on fonts or image files. */
object Icons {
    const val LIVE = 0
    const val MOVIE = 1
    const val SERIES = 2
    const val STAR = 3
    const val SEARCH = 4
    const val SETTINGS = 5
    const val MUTE = 6
    const val PLAY = 7
    const val PAUSE = 8
    const val EYE = 9
    const val EYE_OFF = 10
    const val CHECK = 11
    const val STAR_FILLED = 12
    const val HOME = 13
    const val MORE = 14

    fun draw(c: Canvas, kind: Int, s: Float, p: Paint) {
        p.strokeWidth = s * 0.085f
        p.strokeCap = Paint.Cap.ROUND
        p.strokeJoin = Paint.Join.ROUND
        p.style = Paint.Style.STROKE
        val r = RectF()
        fun rect(l: Float, t: Float, rr: Float, b: Float, rad: Float) {
            r.set(l * s, t * s, rr * s, b * s)
            c.drawRoundRect(r, rad * s, rad * s, p)
        }
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) = c.drawLine(x1 * s, y1 * s, x2 * s, y2 * s, p)
        fun poly(vararg xy: Float, fill: Boolean = false) {
            val path = Path()
            path.moveTo(xy[0] * s, xy[1] * s)
            var i = 2
            while (i < xy.size) { path.lineTo(xy[i] * s, xy[i + 1] * s); i += 2 }
            path.close()
            val old = p.style
            if (fill) p.style = Paint.Style.FILL
            c.drawPath(path, p)
            p.style = old
        }
        when (kind) {
            LIVE -> { rect(0.1f, 0.2f, 0.9f, 0.72f, 0.1f); line(0.34f, 0.86f, 0.66f, 0.86f); line(0.5f, 0.72f, 0.5f, 0.86f) }
            MOVIE -> { rect(0.1f, 0.2f, 0.9f, 0.8f, 0.1f); poly(0.42f, 0.36f, 0.66f, 0.5f, 0.42f, 0.64f) }
            SERIES -> {
                line(0.24f, 0.12f, 0.76f, 0.12f); line(0.16f, 0.24f, 0.84f, 0.24f)
                rect(0.1f, 0.36f, 0.9f, 0.88f, 0.1f); poly(0.43f, 0.5f, 0.64f, 0.62f, 0.43f, 0.74f)
            }
            STAR, STAR_FILLED -> {
                val path = Path()
                for (i in 0 until 10) {
                    val ang = Math.PI * i / 5 - Math.PI / 2
                    val rad = if (i % 2 == 0) 0.42f else 0.18f
                    val x = (0.5f + rad * Math.cos(ang).toFloat()) * s
                    val y = (0.53f + rad * Math.sin(ang).toFloat()) * s
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                path.close()
                val old = p.style
                if (kind == STAR_FILLED) p.style = Paint.Style.FILL
                c.drawPath(path, p)
                p.style = old
            }
            SEARCH -> { c.drawCircle(0.44f * s, 0.44f * s, 0.27f * s, p); line(0.64f, 0.64f, 0.88f, 0.88f) }
            SETTINGS -> {
                c.drawCircle(0.5f * s, 0.5f * s, 0.16f * s, p)
                for (i in 0 until 8) {
                    val a = Math.PI * i / 4
                    val cx = Math.cos(a).toFloat(); val cy = Math.sin(a).toFloat()
                    line(0.5f + 0.3f * cx, 0.5f + 0.3f * cy, 0.5f + 0.42f * cx, 0.5f + 0.42f * cy)
                }
                c.drawCircle(0.5f * s, 0.5f * s, 0.3f * s, p)
            }
            MUTE -> {
                poly(0.1f, 0.4f, 0.28f, 0.4f, 0.5f, 0.2f, 0.5f, 0.8f, 0.28f, 0.6f, 0.1f, 0.6f)
                line(0.66f, 0.38f, 0.9f, 0.62f); line(0.9f, 0.38f, 0.66f, 0.62f)
            }
            PLAY -> poly(0.28f, 0.16f, 0.82f, 0.5f, 0.28f, 0.84f, fill = true)
            PAUSE -> { poly(0.22f, 0.16f, 0.4f, 0.16f, 0.4f, 0.84f, 0.22f, 0.84f, fill = true); poly(0.6f, 0.16f, 0.78f, 0.16f, 0.78f, 0.84f, 0.6f, 0.84f, fill = true) }
            EYE -> {
                r.set(0.08f * s, 0.26f * s, 0.92f * s, 0.74f * s); c.drawOval(r, p)
                c.drawCircle(0.5f * s, 0.5f * s, 0.1f * s, p)
            }
            EYE_OFF -> {
                r.set(0.08f * s, 0.26f * s, 0.92f * s, 0.74f * s); c.drawOval(r, p)
                c.drawCircle(0.5f * s, 0.5f * s, 0.1f * s, p); line(0.14f, 0.86f, 0.86f, 0.14f)
            }
            CHECK -> { line(0.16f, 0.52f, 0.4f, 0.76f); line(0.4f, 0.76f, 0.86f, 0.26f) }
            HOME -> { poly(0.1f, 0.48f, 0.5f, 0.12f, 0.9f, 0.48f); line(0.2f, 0.44f, 0.2f, 0.86f); line(0.8f, 0.44f, 0.8f, 0.86f); line(0.2f, 0.86f, 0.8f, 0.86f); rect(0.4f, 0.58f, 0.6f, 0.86f, 0.04f) }
            MORE -> { c.drawCircle(0.2f * s, 0.5f * s, 0.07f * s, p); c.drawCircle(0.5f * s, 0.5f * s, 0.07f * s, p); c.drawCircle(0.8f * s, 0.5f * s, 0.07f * s, p) }
        }
    }
}

class IconView(ctx: Context, var kind: Int, var tint: Int = C.TEXT) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(canvas: Canvas) {
        p.color = tint
        Icons.draw(canvas, kind, minOf(width, height).toFloat(), p)
    }

    fun set(kind: Int, tint: Int) {
        this.kind = kind
        this.tint = tint
        invalidate()
    }
}

fun icon(ctx: Context, kind: Int, size: Number, tint: Int = C.TEXT): IconView {
    val v = IconView(ctx, kind, tint)
    v.layoutParams = LinearLayout.LayoutParams(u(size), u(size))
    return v
}

/** Two letters standing in for a missing logo or poster. */
fun initials(name: String): String {
    val words = name.split(' ').map { w -> w.filter { it.isLetterOrDigit() } }.filter { it.isNotEmpty() }
    return when {
        words.isEmpty() -> "?"
        words.size == 1 -> words[0].take(2).uppercase()
        else -> (words[0].take(1) + words[1].take(1)).uppercase()
    }
}

/** Placeholder look for items without artwork: a soft colour picked from the title. */
fun placeholderFor(title: String, radius: Number = 14): GradientDrawable {
    val h = (Math.abs(title.hashCode()) % 360).toFloat()
    val c1 = Color.HSVToColor(floatArrayOf(h, 0.45f, 0.42f))
    val c2 = Color.HSVToColor(floatArrayOf((h + 40) % 360, 0.5f, 0.25f))
    return gradient(c1, c2, radius)
}

/** Generic RecyclerView adapter: build a view once, bind it many times. */
class ListAdapter<T>(
    private val make: (ViewGroup) -> View,
    private val bind: (View, T, Int) -> Unit,
) : RecyclerView.Adapter<ListAdapter.VH>() {
    class VH(v: View) : RecyclerView.ViewHolder(v)

    private var list: MutableList<T> = ArrayList()

    var items: List<T>
        get() = list
        set(v) { list = ArrayList(v); notifyDataSetChanged() }

    /** Moves one entry; the view (and the remote's focus on it) moves with it. */
    fun move(from: Int, to: Int) {
        if (from !in list.indices || to !in list.indices || from == to) return
        val x = list.removeAt(from)
        list.add(to, x)
        notifyItemMoved(from, to)
        notifyItemChanged(from)
        notifyItemChanged(to)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = VH(make(parent))
    override fun onBindViewHolder(holder: VH, position: Int) = bind(holder.itemView, list[position], position)
    override fun getItemCount() = list.size
}

/** After a list is replaced the focused row is gone; put the focus back so the remote never falls to the top bar. */
fun RecyclerView.refocus(wasFocused: Boolean, pos: Int = 0) {
    if (!wasFocused) return
    post { findViewHolderForAdapterPosition(pos.coerceAtLeast(0))?.itemView?.requestFocus() ?: requestFocus() }
}

fun horizontalRow(ctx: Context, heightUnits: Number): RecyclerView {
    val rv = RecyclerView(ctx)
    rv.layoutManager = LinearLayoutManager(ctx, LinearLayoutManager.HORIZONTAL, false)
    rv.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, u(heightUnits))
    rv.clipToPadding = false
    rv.clipChildren = false
    rv.setPadding(u(48), u(14), u(48), u(14))
    rv.overScrollMode = View.OVER_SCROLL_NEVER
    rv.itemAnimator = null
    return rv
}

/** Artwork card with the title underneath. Used in rows and grids. On focus it lifts and catches the light, like tvOS. */
class Poster(ctx: Context, private val w: Int, private val h: Int, private val fitLogo: Boolean = false) : LinearLayout(ctx) {
    private val frame = FrameLayout(ctx)
    val image = ImageView(ctx)
    private val fallback = TextView(ctx)
    private val sheen = View(ctx)
    private val bar = View(ctx)
    private val barBg = View(ctx)
    private val title = label(ctx, "", 15, C.TEXT, false)
    private var name = ""
    private var img = ""
    var onFocus: ((Boolean) -> Unit)? = null

    init {
        orientation = VERTICAL
        layoutParams = RecyclerView.LayoutParams(u(w) + u(16), ViewGroup.LayoutParams.WRAP_CONTENT)
        setPadding(u(8), 0, u(8), 0)
        clipChildren = false
        frame.layoutParams = LayoutParams(u(w), u(h))
        frame.roundClip(14)
        image.scaleType = if (fitLogo) ImageView.ScaleType.FIT_CENTER else ImageView.ScaleType.CENTER_CROP
        if (fitLogo) image.setPadding(u(22), u(18), u(22), u(18))
        frame.addView(image, FrameLayout.LayoutParams(-1, -1))
        fallback.setTextSize(TypedValue.COMPLEX_UNIT_PX, u(if (fitLogo) 34 else 16).toFloat())
        fallback.setTextColor(0xCCFFFFFF.toInt())
        fallback.gravity = Gravity.CENTER
        fallback.setPadding(u(10), u(10), u(10), u(10))
        fallback.maxLines = 4
        fallback.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        frame.addView(fallback, FrameLayout.LayoutParams(-1, -1))
        // the "light" that sweeps over a focused card
        sheen.background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0x38FFFFFF, 0x00FFFFFF, 0x00FFFFFF))
        sheen.visibility = GONE
        frame.addView(sheen, FrameLayout.LayoutParams(-1, -1))
        barBg.setBackgroundColor(0x66000000)
        bar.setBackgroundColor(C.ACCENT)
        frame.addView(barBg, FrameLayout.LayoutParams(-1, u(4), Gravity.BOTTOM))
        frame.addView(bar, FrameLayout.LayoutParams(0, u(4), Gravity.BOTTOM))
        addView(frame)
        title.maxLines = 2
        title.ellipsize = android.text.TextUtils.TruncateAt.END
        title.setLineSpacing(0f, 1.05f)
        addView(title, lp(-1, -2).m(2, 8, 2, 0))
        liftOnFocus(1.09f) { focus(it) }
    }

    private fun focus(on: Boolean) {
        sheen.visibility = if (on) VISIBLE else GONE
        title.setTextColor(if (on) C.TEXT else C.MUTED)
        if (on) Ambient.focus(name, img)
        onFocus?.invoke(on)
    }

    /** [progress] in 0..1, or negative to hide the bar. */
    fun bind(name: String, imageUrl: String, progress: Float = -1f) {
        this.name = name
        this.img = imageUrl
        title.text = name
        title.setTextColor(if (hasFocus()) C.TEXT else C.MUTED)
        frame.background = if (fitLogo) glass(14, true) else placeholderFor(name)
        // the name (or its initials) shows until the picture arrives, and stays if there is none
        fallback.text = if (fitLogo) initials(name) else name
        fallback.visibility = VISIBLE
        Images.load(image, imageUrl, u(w), u(h), null) { fallback.visibility = GONE }
        val show = progress >= 0f
        barBg.visibility = if (show) VISIBLE else GONE
        bar.visibility = if (show) VISIBLE else GONE
        if (show) bar.layoutParams = FrameLayout.LayoutParams((u(w) * progress.coerceIn(0f, 1f)).toInt(), u(4), Gravity.BOTTOM)
    }
}

fun Activity.immersive() {
    @Suppress("DEPRECATION")
    window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
        View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
    window.decorView.layoutDirection = if (L.rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
}
