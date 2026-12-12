package app.elara.tv

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.drawable.Drawable

/**
 * The look: dark grey glass. Four knobs the viewer can turn (Settings > Appearance):
 * tint colour, tint strength, brightness of the grey, and how see-through the panels are.
 */
object Theme {
    class Preset(val top: Int, val mid: Int, val bottom: Int, val glow1: Int, val glow2: Int, val accent: Int)

    /** Ready-made colour schemes: a diagonal gradient with two glows. After them comes "Graphite", the grey you tint yourself. */
    val PRESETS = listOf(
        Preset(0xFF0E6BA8.toInt(), 0xFF3A1C8C.toInt(), 0xFF5B1A96.toInt(), 0xFF18C8D8.toInt(), 0xFFB04AE8.toInt(), 0xFF9FE8FF.toInt()), // Aurora
        Preset(0xFF0B2A5B.toInt(), 0xFF14186B.toInt(), 0xFF0A0F3A.toInt(), 0xFF3B82F6.toInt(), 0xFF8B5CF6.toInt(), 0xFFA5C8FF.toInt()), // Midnight
        Preset(0xFF7A1F5C.toInt(), 0xFF5A1670.toInt(), 0xFF2B1260.toInt(), 0xFFFF7A59.toInt(), 0xFFFFC857.toInt(), 0xFFFFC9A8.toInt()), // Sunset
        Preset(0xFF0B5D5A.toInt(), 0xFF0F3D6E.toInt(), 0xFF1B2A63.toInt(), 0xFF2DD4BF.toInt(), 0xFF34D399.toInt(), 0xFFA7F3D0.toInt()), // Emerald
        Preset(0xFF8B1E4A.toInt(), 0xFF4A1A7A.toInt(), 0xFF1F1A5E.toInt(), 0xFFF472B6.toInt(), 0xFFC084FC.toInt(), 0xFFFFC2E0.toInt()), // Rose
        Preset(0xFF343438.toInt(), 0xFF28282B.toInt(), 0xFF1B1B1E.toInt(), 0xFF0A84FF.toInt(), 0xFF5E5CE6.toInt(), 0xFF0A84FF.toInt()), // Apple
    )
    const val APPLE = 5

    /** Tint colours for Graphite: hue in degrees, or -1 for neutral grey. */
    val HUES = intArrayOf(-1, 210, 185, 150, 45, 18, 340, 275)
    private val TINT_SAT = floatArrayOf(0f, 0.10f, 0.20f, 0.32f)
    private val LEVEL_V = floatArrayOf(0.11f, 0.15f, 0.19f, 0.24f, 0.30f)
    private val BRIGHT = floatArrayOf(0.70f, 0.85f, 1.0f, 1.15f, 1.30f)
    private val GLASS_A = floatArrayOf(0.05f, 0.09f, 0.14f)
    private val GLASS_A2 = floatArrayOf(0.09f, 0.14f, 0.20f)
    private val STROKE_A = floatArrayOf(0.07f, 0.11f, 0.17f)

    private fun hsv(h: Float, s: Float, v: Float) = Color.HSVToColor(floatArrayOf(((h % 360) + 360) % 360, s.coerceIn(0f, 1f), v.coerceIn(0f, 1f)))
    private fun white(a: Float) = Color.argb((a * 255).toInt(), 255, 255, 255)

    private fun scale(c: Int, f: Float): Int {
        val v = FloatArray(3)
        Color.colorToHSV(c, v)
        v[2] = (v[2] * f).coerceIn(0f, 1f)
        return Color.HSVToColor(v)
    }

    private fun withAlpha(c: Int, a: Int) = Color.argb(a, Color.red(c), Color.green(c), Color.blue(c))

    fun apply() {
        val level = Prefs.themeLevel.coerceIn(0, 4)
        val glass = Prefs.themeGlass.coerceIn(0, 2)
        val preset = Prefs.themePreset.coerceIn(0, PRESETS.size)
        if (preset < PRESETS.size) {
            val p = PRESETS[preset]
            val f = BRIGHT[level]
            C.BG_TOP = scale(p.top, f)
            C.BG_MID = scale(p.mid, f)
            C.BG_BOTTOM = scale(p.bottom, f)
            C.BG = C.BG_MID
            C.GLOW1 = withAlpha(p.glow1, 84)
            C.GLOW2 = withAlpha(p.glow2, 64)
            C.ACCENT = p.accent
            C.MUTED = 0xFFC9C9DA.toInt()
        } else {
            val hue = Prefs.themeHue
            val tint = Prefs.themeTint.coerceIn(0, 3)
            val h = if (hue < 0) 220f else hue.toFloat()
            val sat = if (hue < 0) 0f else TINT_SAT[tint]
            val v = LEVEL_V[level]
            C.BG_TOP = hsv(h, sat, v * 1.28f)
            C.BG_BOTTOM = hsv(h, sat, v * 0.78f)
            C.BG = hsv(h, sat, v)
            C.BG_MID = C.BG
            // soft colour glows behind the glass, so the see-through panels have something to show
            val glowSat = if (hue < 0) 0.30f else (0.35f + 0.18f * tint).coerceAtMost(0.8f)
            C.GLOW1 = withAlpha(hsv(h, glowSat, 0.95f), if (hue < 0) 46 else 70)
            C.GLOW2 = withAlpha(hsv(h + 50, glowSat, 0.85f), if (hue < 0) 30 else 52)
            C.ACCENT = if (hue < 0) 0xFFE9E9EF.toInt() else hsv(h, 0.38f, 1f)
            C.MUTED = 0xFFB0B0BA.toInt()
        }
        C.SURFACE = white(GLASS_A[glass])
        C.SURFACE2 = white(GLASS_A2[glass])
        C.STROKE = white(STROKE_A[glass])
        C.FOCUS_FILL = white(0.26f)
        C.FOCUS = 0xFFF5F5F7.toInt()
        C.TEXT = 0xFFF5F5FA.toInt()
    }
}

/** Palette. Set by [Theme.apply]; read everywhere. */
object C {
    var BG = 0xFF262628.toInt()
    var BG_TOP = 0xFF323235.toInt()
    var BG_MID = 0xFF262628.toInt()
    var BG_BOTTOM = 0xFF1E1E20.toInt()
    var GLOW1 = 0x2E8FA8FF
    var GLOW2 = 0x1EA88FFF
    var SURFACE = 0x17FFFFFF
    var SURFACE2 = 0x24FFFFFF
    var STROKE = 0x1CFFFFFF
    var FOCUS_FILL = 0x33FFFFFF
    var FOCUS = 0xFFF5F5F7.toInt()
    var TEXT = 0xFFF2F2F5.toInt()
    var MUTED = 0xFFB0B0BA.toInt()
    var ACCENT = 0xFFE9E9EF.toInt()
    val RED = 0xFFFF5A52.toInt()
    val GREEN = 0xFF34D058.toInt()
}

/** The screen background: a graded grey with two soft colour glows. The first glow takes the colour of whatever is focused. */
class Backdrop(primary: Boolean = true) : Drawable() {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private var base: Shader? = null
    private var g1: Shader? = null
    private var g2: Shader? = null
    private var glow = C.GLOW1
    private var anim: android.animation.ValueAnimator? = null

    init { if (primary) Ambient.backdrop = this }

    private fun build() {
        val b = bounds
        val w = b.width().toFloat()
        val h = b.height().toFloat()
        if (w <= 0f) return
        base = LinearGradient(0f, 0f, w * 0.55f, h, intArrayOf(C.BG_TOP, C.BG_MID, C.BG_BOTTOM), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        g1 = RadialGradient(w * 0.2f, h * 0.06f, maxOf(w, h) * 0.66f, glow, Color.TRANSPARENT, Shader.TileMode.CLAMP)
        g2 = RadialGradient(w * 0.88f, h * 0.95f, maxOf(w, h) * 0.55f, C.GLOW2, Color.TRANSPARENT, Shader.TileMode.CLAMP)
    }

    override fun onBoundsChange(b: android.graphics.Rect) = build()

    /** Fades the main glow to [color] (about 0.4 s), like the Apple TV background following the artwork. */
    fun ambient(color: Int) {
        val target = Color.argb(88, Color.red(color), Color.green(color), Color.blue(color))
        anim?.cancel()
        val from = glow
        val a = android.animation.ValueAnimator.ofObject(android.animation.ArgbEvaluator(), from, target)
        a.duration = 450
        a.addUpdateListener { glow = it.animatedValue as Int; build(); invalidateSelf() }
        a.start()
        anim = a
    }

    override fun draw(c: Canvas) {
        val r = bounds
        p.shader = base; c.drawRect(r, p)
        p.shader = g1; c.drawRect(r, p)
        p.shader = g2; c.drawRect(r, p)
    }

    override fun setAlpha(a: Int) {}
    override fun setColorFilter(f: ColorFilter?) {}
    @Suppress("OVERRIDE_DEPRECATION")
    override fun getOpacity() = PixelFormat.OPAQUE
}

/** Tells the background what is in focus, so the whole screen takes its colour. */
object Ambient {
    var backdrop: Backdrop? = null

    /** A colour for a title: from its picture if that is known, else a steady colour picked from the name. */
    fun colorFor(title: String, img: String?): Int {
        Images.colorOf(img)?.let { return it }
        var h = -2128831035
        for (ch in title) { h = h xor ch.code; h *= 16777619 }
        return Color.HSVToColor(floatArrayOf((Math.abs(h) % 360).toFloat(), 0.55f, 0.95f))
    }

    fun focus(title: String, img: String?) { backdrop?.ambient(colorFor(title, img)) }
}
