package app.elara.tv

/**
 * Providers list one channel many times, once per quality ("BEIN SPORT 1 HQ 4M", "... H265 FHD 4M").
 * This groups those lines back into one channel with a list of qualities. It only reads names: nothing
 * is changed in the database, so the provider's own list is always still there.
 *
 * A direct port of the Windows app's quality.rs, so both apps group channels the same way.
 */
object Quality {
    class Split(val base: String, val label: String, val score: Double, val hevc: Boolean)

    private fun isDigit(c: Char) = c in '0'..'9'

    private fun bitrate(tok: String): Double? {
        if (tok.isEmpty()) return null
        val unit = when (tok.last()) {
            'M' -> 1.0
            'K' -> 0.001
            else -> return null
        }
        val num = tok.dropLast(1)
        if (num.isEmpty() || !num.all { isDigit(it) || it == '/' } || num.startsWith('/') || num.endsWith('/')) return null
        return num.split('/').mapNotNull { it.toDoubleOrNull() }.maxOrNull()?.times(unit)
    }

    private fun tier(tok: String): Double? = when (tok) {
        "MINI", "NANO", "LOW", "LITE" -> 0.0
        "SD" -> 1.0
        "HQ", "PURE" -> 2.0
        "HD", "720P", "1080I" -> 3.0
        "FHD", "1080P", "POWER", "MAX" -> 4.0
        "UHD", "4K", "2160P", "ULTRA" -> 5.0
        "8K" -> 6.0
        else -> null
    }

    private fun isCodec(tok: String) = tok == "H265" || tok == "HEVC" || tok == "H.265" || tok == "H264" || tok == "H.264" || tok == "AVC"
    private fun isNoise(tok: String) = tok == "50FPS" || tok == "60FPS" || tok == "25FPS" || tok == "30FPS" || tok == "|" || tok == "-"
    private fun isQuality(tok: String) = tier(tok) != null || isCodec(tok) || isNoise(tok) || bitrate(tok) != null

    private val ws = Regex("\\s+")
    private fun words(s: String) = s.trim().split(ws).filter { it.isNotEmpty() }

    /** Splits a channel name into its base and its quality words. */
    fun split(name: String): Split {
        val toks = words(name)
        if (toks.isEmpty()) return Split(name, "Standard", 0.0, false)
        var end = toks.size
        while (end > 1 && isQuality(toks[end - 1].uppercase())) end--
        val base = toks.subList(0, end).joinToString(" ")
        val rest = toks.subList(end, toks.size)
        var score = 0.0
        var hevc = false
        for (t in rest) {
            val u = t.uppercase()
            tier(u)?.let { score += it * 10.0 }
            bitrate(u)?.let { score += minOf(it, 20.0) }
            if (u == "H265" || u == "HEVC" || u == "H.265") hevc = true
        }
        val label = rest.filter { !isNoise(it.uppercase()) }.joinToString(" ")
        return Split(base, label.ifEmpty { "Standard" }, score, hevc)
    }

    /** `Bein Movies HD1` and `BEIN MOVIES 1` both give `BEIN MOVIES 1`; `STC TV 1HD` gives `STC TV 1`. */
    private fun canon(base: String): List<String> = words(base).map { t ->
        val u = t.uppercase()
        val digits = u.filter { isDigit(it) }
        val letters = u.filter { !isDigit(it) }
        if (digits.isNotEmpty() && letters.isNotEmpty() && (tier(letters) != null || isCodec(letters))) digits else u
    }

    /** `BEIN SPORT 3` -> (`BEIN SPORT`, 3): the channel's family and its number, when it has one. */
    private fun seriesOf(base: String): Pair<String, Long>? {
        val toks = canon(base)
        val i = toks.indexOfLast { it.isNotEmpty() && it.all { c -> isDigit(c) } }
        if (i < 0) return null
        val n = toks[i].toLongOrNull()?.takeIf { it <= 4294967295L } ?: return null
        val rest = toks.filterIndexed { j, t -> j != i && !isQuality(t) }
        if (rest.isEmpty()) return null
        return rest.joinToString(" ") to n
    }

    /** Numbered channels of one family sit together in numeric order, the family where its first member was. */
    private fun cluster(list: List<Row>): List<Row> {
        val info = list.map { seriesOf(it.base.ifEmpty { split(it.variants[0].item.title).base }) }
        val count = HashMap<String, Int>()
        for (x in info) if (x != null) count[x.first] = (count[x.first] ?: 0) + 1
        val taken = BooleanArray(list.size)
        val order = ArrayList<Int>(list.size)
        for (i in list.indices) {
            if (taken[i]) continue
            val inf = info[i]
            if (inf != null && (count[inf.first] ?: 0) >= 2) {
                val members = (i until list.size).filter { j -> !taken[j] && info[j]?.first == inf.first }
                    .sortedWith(compareBy({ info[it]?.second ?: 0L }, { it }))
                for (j in members) { taken[j] = true; order.add(j) }
            } else {
                taken[i] = true
                order.add(i)
            }
        }
        return order.map { list[it] }
    }

    /** The category name without its trailing quality words: `BEIN SPORT H265 FHD 4M` -> `BEIN SPORT`. */
    fun family(group: String): String = split(group.trim()).base

    private fun groupTier(group: String): Triple<String, Double, Boolean>? {
        val s = split(group.trim())
        return if (s.base == group.trim() || s.label == "Standard") null else Triple(s.label, s.score, s.hevc)
    }

    /** Every line stays its own entry. */
    fun plain(items: List<Item>): List<Row> =
        items.map { Row("id:${it.id}", it.title, listOf(Variant(it, "Standard", 0.0, false))) }

    /**
     * Groups lines of the same channel that differ only by quality, keeping the provider's order
     * (a channel appears where its first line did). [across]: categories that are one quality of the
     * same family count as one category. [groupOf] gives the category name of an item.
     */
    fun merge(items: List<Item>, across: Boolean, groupOf: (Item) -> String): List<Row> {
        class Acc(val key: String, var name: String, val variants: ArrayList<Variant>)
        val out = ArrayList<Acc>()
        val index = HashMap<String, Int>()
        // a category name repeats for thousands of channels: work it out once
        val famOf = HashMap<String, String>()
        val tierOf = HashMap<String, Triple<String, Double, Boolean>?>()
        for (it in items) {
            val sp = split(it.title)
            var label = sp.label
            var score = sp.score
            var hevc = sp.hevc
            val group = groupOf(it)
            if (label == "Standard") {
                val gt = if (tierOf.containsKey(group)) tierOf[group] else groupTier(group).also { t -> tierOf[group] = t }
                gt?.let { g -> label = g.first; score = g.second; hevc = g.third }
            }
            val cat = if (across) famOf.getOrPut(group) { family(group) } else group
            val key = cat.uppercase() + "|" + canon(sp.base).joinToString(" ")
            val v = Variant(it, label, score, hevc)
            val at = index[key]
            if (at != null) {
                out[at].variants.add(v)
            } else {
                index[key] = out.size
                out.add(Acc(key, sp.base, arrayListOf(v)))
            }
        }
        val rows = out.map { a ->
            if (a.variants.size == 1) {
                Row(a.key, a.variants[0].item.title, a.variants, a.name)
            } else {
                Row(a.key, a.name, a.variants.sortedByDescending { it.score }, a.name)
            }
        }
        return cluster(rows)
    }
}
