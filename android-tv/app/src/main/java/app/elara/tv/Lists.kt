package app.elara.tv

import java.text.Collator

/** A category as the viewer sees it: a real category, or a family of "one per quality" categories folded into one. */
class CatEntry(val id: String, val name: String, val members: List<String>, val count: Int, val hidden: Boolean)

/** Builds the lists shown by the browse screen and zapped through by the player, so both always agree. */
object Lists {
    const val ALL = "*"
    const val FAV = "#fav"
    private const val FAM = "fam:"

    /** Bumped when categories are hidden / moved, so remembered lists are rebuilt. */
    @Volatile var version = 0

    // Merging a big list takes a while on a weak TV, so the last few merged lists are kept.
    private val cache = object : LinkedHashMap<String, List<Row>>(6, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<Row>>?) = size > 3
    }

    private fun folds(kind: Int) = kind == LIVE && Prefs.mergeLines && Prefs.foldGroups

    /** Categories in the viewer's order. Hidden ones are left out unless [showHidden]. */
    fun entries(pl: Playlist, kind: Int, showHidden: Boolean = Prefs.showHidden): List<CatEntry> =
        fold(Repo.store.categories(pl.id, kind), folds(kind), showHidden)

    /** Turns categories into entries; with [fold], quality-named categories of one family become one entry. */
    fun fold(cats: List<Category>, fold: Boolean, showHidden: Boolean): List<CatEntry> {
        val out = ArrayList<CatEntry>()
        if (!fold) {
            cats.forEach { out.add(CatEntry(it.id, it.name, listOf(it.id), it.count, it.hidden)) }
        } else {
            val at = HashMap<String, Int>()
            for (c in cats) {
                val fam = Quality.family(c.name)
                if (fam == c.name.trim() || fam.isEmpty()) {
                    out.add(CatEntry(c.id, c.name, listOf(c.id), c.count, c.hidden))
                    continue
                }
                val key = fam.uppercase()
                val i = at[key]
                if (i == null) {
                    at[key] = out.size
                    out.add(CatEntry(FAM + key, fam, listOf(c.id), c.count, c.hidden))
                } else {
                    val e = out[i]
                    out[i] = CatEntry(e.id, e.name, e.members + c.id, maxOf(e.count, c.count), e.hidden && c.hidden)
                }
            }
        }
        return if (showHidden) out else out.filter { !it.hidden }
    }

    /** The real category ids behind an entry id. */
    fun members(pl: Playlist, kind: Int, cid: String): List<String> {
        if (!cid.startsWith(FAM)) return listOf(cid)
        val key = cid.removePrefix(FAM)
        return Repo.store.categories(pl.id, kind).filter { Quality.family(it.name).uppercase() == key }.map { it.id }
    }

    fun favIds(pl: Playlist, kind: Int): HashSet<String> {
        val s = HashSet<String>()
        Repo.store.favorites(pl.id, kind).forEach { s.add(it.id) }
        return s
    }

    /** The channel list for one category entry ([ALL], [FAV] or an entry id), merged and sorted as the viewer chose. */
    fun live(pl: Playlist, cid: String): List<Row> {
        if (cid == FAV) return sorted(pl, cid, build(pl, cid))
        val key = "${pl.id}|${pl.synced}|$cid|${Prefs.mergeLines}|${Prefs.foldGroups}|${Prefs.showHidden}|$version"
        val hit = synchronized(cache) { cache[key] }
        val base = hit ?: build(pl, cid).also { synchronized(cache) { cache[key] = it } }
        return sorted(pl, cid, base)
    }

    private fun build(pl: Playlist, cid: String): List<Row> {
        val s = Repo.store
        val cats = s.categories(pl.id, LIVE)
        val nameOf = HashMap<String, String>()
        val hidden = HashSet<String>()
        for (c in cats) { nameOf[c.id] = c.name; if (c.hidden) hidden.add(c.id) }
        val items = when (cid) {
            ALL -> s.items(pl.id, LIVE, null).let { if (Prefs.showHidden) it else it.filter { i -> i.cid !in hidden } }
            FAV -> s.favorites(pl.id, LIVE)
            else -> s.itemsIn(pl.id, LIVE, members(pl, LIVE, cid))
        }
        return if (Prefs.mergeLines) Quality.merge(items, Prefs.foldGroups) { nameOf[it.cid] ?: "" } else Quality.plain(items)
    }

    fun sorted(pl: Playlist, cid: String, rows: List<Row>): List<Row> =
        sortRows(rows, Prefs.sort, cid, if (Prefs.sort == "mine" && cid != ALL && cid != FAV) Repo.store.order(pl.id, cid) else emptyMap())

    /** "provider": as given. "az": by name. "mine": the viewer's own order inside one category; anything not placed keeps its place after. */
    fun sortRows(rows: List<Row>, mode: String, cid: String, order: Map<String, Int>): List<Row> = when {
        cid == FAV -> rows
        mode == "az" -> {
            val col = Collator.getInstance()
            rows.sortedWith { a, b -> col.compare(a.name, b.name) }
        }
        mode == "mine" && cid != ALL && order.isNotEmpty() ->
            rows.withIndex().sortedBy { (i, r) -> order[r.key] ?: (1_000_000 + i) }.map { it.value }
        else -> rows
    }

    /** True if any quality of this channel is a favourite. */
    fun isFav(row: Row, favs: Set<String>) = row.variants.any { it.item.id in favs }

    /** Star / unstar a channel (all its qualities together). Returns the new state. */
    fun toggleFav(pl: Playlist, row: Row, favs: MutableSet<String>): Boolean {
        val s = Repo.store
        return if (isFav(row, favs)) {
            for (v in row.variants) { s.setFav(pl.id, LIVE, v.item.id, false); favs.remove(v.item.id) }
            false
        } else {
            val v = row.pick(pl.id)
            s.setFav(pl.id, LIVE, v.item.id, true)
            favs.add(v.item.id)
            true
        }
    }
}
