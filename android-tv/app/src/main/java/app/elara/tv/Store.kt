package app.elara.tv

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.database.sqlite.SQLiteStatement

class CatalogWriter(db: SQLiteDatabase, private val pl: String) {
    private val catStmt: SQLiteStatement =
        db.compileStatement("INSERT OR REPLACE INTO cats(pl,kind,cid,name,pos) VALUES(?,?,?,?,?)")
    private val itemStmt: SQLiteStatement =
        db.compileStatement("INSERT OR REPLACE INTO items(pl,kind,iid,title,norm,cid,img,ext,url,extra,pos,added) VALUES(?,?,?,?,?,?,?,?,?,?,?,?)")
    private var catPos = 0L
    private var itemPos = 0L

    fun cat(kind: Int, c: Category) {
        catStmt.clearBindings()
        catStmt.bindString(1, pl)
        catStmt.bindLong(2, kind.toLong())
        catStmt.bindString(3, c.id)
        catStmt.bindString(4, c.name)
        catStmt.bindLong(5, catPos++)
        catStmt.executeInsert()
    }

    fun item(i: Item) {
        itemStmt.clearBindings()
        itemStmt.bindString(1, pl)
        itemStmt.bindLong(2, i.kind.toLong())
        itemStmt.bindString(3, i.id)
        itemStmt.bindString(4, i.title)
        itemStmt.bindString(5, Norm.text(i.title))
        itemStmt.bindString(6, i.cid)
        itemStmt.bindString(7, i.img)
        itemStmt.bindString(8, i.ext)
        itemStmt.bindString(9, i.url)
        itemStmt.bindString(10, i.extra)
        itemStmt.bindLong(11, itemPos++)
        itemStmt.bindLong(12, i.added)
        itemStmt.executeInsert()
    }

    fun close() {
        catStmt.close()
        itemStmt.close()
    }
}

class Store(ctx: Context) : SQLiteOpenHelper(ctx.applicationContext, "elara.db", null, 2) {

    override fun onConfigure(db: SQLiteDatabase) {
        db.enableWriteAheadLogging()
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE playlists(id TEXT PRIMARY KEY, name TEXT, type INTEGER, server TEXT, user TEXT, pass TEXT, url TEXT, synced INTEGER, ord INTEGER)")
        db.execSQL("CREATE TABLE cats(pl TEXT, kind INTEGER, cid TEXT, name TEXT, pos INTEGER, PRIMARY KEY(pl,kind,cid))")
        db.execSQL("CREATE TABLE items(pl TEXT, kind INTEGER, iid TEXT, title TEXT, norm TEXT, cid TEXT, img TEXT, ext TEXT, url TEXT, extra TEXT, pos INTEGER, added INTEGER DEFAULT 0, PRIMARY KEY(pl,kind,iid))")
        db.execSQL("CREATE INDEX i_items_cat ON items(pl,kind,cid,pos)")
        db.execSQL("CREATE TABLE favs(pl TEXT, kind INTEGER, iid TEXT, ts INTEGER, PRIMARY KEY(pl,kind,iid))")
        db.execSQL("CREATE TABLE hist(pl TEXT, key TEXT, kind INTEGER, title TEXT, img TEXT, url TEXT, pos INTEGER, dur INTEGER, ts INTEGER, PRIMARY KEY(pl,key))")
        createPrefs(db)
    }

    private fun createPrefs(db: SQLiteDatabase) {
        // the viewer's own order and hidden flags for categories, and the order of channels inside one
        db.execSQL("CREATE TABLE cprefs(pl TEXT, kind INTEGER, cid TEXT, hidden INTEGER, pos INTEGER, PRIMARY KEY(pl,kind,cid))")
        db.execSQL("CREATE TABLE corder(pl TEXT, cid TEXT, mkey TEXT, pos INTEGER, PRIMARY KEY(pl,cid,mkey))")
    }

    override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) {
        if (old < 2) {
            db.execSQL("ALTER TABLE items ADD COLUMN added INTEGER DEFAULT 0")
            createPrefs(db)
            // reload every library once, so the new "added" dates are filled in
            db.execSQL("UPDATE playlists SET synced=0")
        }
    }

    // ---- playlists

    fun playlists(): List<Playlist> {
        val out = ArrayList<Playlist>()
        readableDatabase.rawQuery("SELECT id,name,type,server,user,pass,url,synced FROM playlists ORDER BY ord", null).use { c ->
            while (c.moveToNext()) {
                out.add(Playlist(c.getString(0), c.getString(1), c.getInt(2), c.getString(3), c.getString(4), c.getString(5), c.getString(6), c.getLong(7)))
            }
        }
        return out
    }

    fun savePlaylist(p: Playlist) {
        val v = ContentValues()
        v.put("id", p.id); v.put("name", p.name); v.put("type", p.type); v.put("server", p.server)
        v.put("user", p.user); v.put("pass", p.pass); v.put("url", p.url); v.put("synced", p.synced)
        val db = writableDatabase
        val updated = db.update("playlists", v, "id=?", arrayOf(p.id))
        if (updated == 0) {
            v.put("ord", System.currentTimeMillis())
            db.insert("playlists", null, v)
        }
    }

    fun deletePlaylist(id: String) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            for (t in listOf("playlists" to "id", "cats" to "pl", "items" to "pl", "favs" to "pl", "hist" to "pl")) {
                db.delete(t.first, "${t.second}=?", arrayOf(id))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    // ---- catalog

    /** Replaces a playlist's catalog atomically: if [fill] throws, the old catalog stays. */
    fun replaceCatalog(pl: String, fill: (CatalogWriter) -> Unit) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("cats", "pl=?", arrayOf(pl))
            db.delete("items", "pl=?", arrayOf(pl))
            val w = CatalogWriter(db, pl)
            try {
                fill(w)
            } finally {
                w.close()
            }
            db.execSQL("UPDATE playlists SET synced=? WHERE id=?", arrayOf<Any>(System.currentTimeMillis(), pl))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** Categories in the viewer's own order (provider order for the ones never moved), with item counts. */
    fun categories(pl: String, kind: Int): List<Category> {
        val counts = HashMap<String, Int>()
        readableDatabase.rawQuery("SELECT cid, COUNT(*) FROM items WHERE pl=? AND kind=? GROUP BY cid", arrayOf(pl, kind.toString())).use { c ->
            while (c.moveToNext()) counts[c.getString(0)] = c.getInt(1)
        }
        val out = ArrayList<Category>()
        readableDatabase.rawQuery(
            "SELECT c.cid, c.name, COALESCE(p.hidden,0) FROM cats c LEFT JOIN cprefs p ON p.pl=c.pl AND p.kind=c.kind AND p.cid=c.cid " +
                "WHERE c.pl=? AND c.kind=? ORDER BY COALESCE(p.pos, 1000000 + c.pos)",
            arrayOf(pl, kind.toString()),
        ).use { c ->
            while (c.moveToNext()) out.add(Category(c.getString(0), c.getString(1), counts[c.getString(0)] ?: 0, c.getInt(2) != 0))
        }
        return out
    }

    /** Saves the whole category order and which ones are hidden. */
    fun saveCatPrefs(pl: String, kind: Int, order: List<String>, hidden: Set<String>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("cprefs", "pl=? AND kind=?", arrayOf(pl, kind.toString()))
            order.forEachIndexed { i, cid ->
                db.execSQL("INSERT OR REPLACE INTO cprefs(pl,kind,cid,hidden,pos) VALUES(?,?,?,?,?)", arrayOf<Any>(pl, kind, cid, if (cid in hidden) 1 else 0, i))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** Items of several categories at once (a folded "family" of categories). */
    fun itemsIn(pl: String, kind: Int, cids: List<String>, limit: Int = 30000): List<Item> {
        if (cids.isEmpty()) return emptyList()
        val out = ArrayList<Item>()
        val marks = cids.joinToString(",") { "?" }
        readableDatabase.rawQuery(
            "SELECT $cols FROM items WHERE pl=? AND kind=? AND cid IN ($marks) ORDER BY pos LIMIT $limit",
            arrayOf(pl, kind.toString()) + cids.toTypedArray(),
        ).use { c -> while (c.moveToNext()) out.add(item(c)) }
        return out
    }

    /** The newest titles, for the home screen. */
    fun latest(pl: String, kind: Int, limit: Int): List<Item> {
        val out = ArrayList<Item>()
        readableDatabase.rawQuery(
            "SELECT $cols FROM items WHERE pl=? AND kind=? ORDER BY added DESC, pos DESC LIMIT $limit",
            arrayOf(pl, kind.toString()),
        ).use { c -> while (c.moveToNext()) out.add(item(c)) }
        return out
    }

    /** The viewer's own order of channels inside one category: row key -> place. */
    fun order(pl: String, cid: String): Map<String, Int> {
        val m = HashMap<String, Int>()
        readableDatabase.rawQuery("SELECT mkey,pos FROM corder WHERE pl=? AND cid=?", arrayOf(pl, cid)).use { c ->
            while (c.moveToNext()) m[c.getString(0)] = c.getInt(1)
        }
        return m
    }

    fun saveOrder(pl: String, cid: String, keys: List<String>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("corder", "pl=? AND cid=?", arrayOf(pl, cid))
            keys.forEachIndexed { i, k -> db.execSQL("INSERT OR REPLACE INTO corder(pl,cid,mkey,pos) VALUES(?,?,?,?)", arrayOf<Any>(pl, cid, k, i)) }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun clearOrder(pl: String, cid: String) {
        writableDatabase.delete("corder", "pl=? AND cid=?", arrayOf(pl, cid))
    }

    fun setFav(pl: String, kind: Int, id: String, on: Boolean) {
        if (isFav(pl, kind, id) != on) toggleFav(pl, kind, id)
    }

    fun count(pl: String, kind: Int): Int =
        readableDatabase.rawQuery("SELECT COUNT(*) FROM items WHERE pl=? AND kind=?", arrayOf(pl, kind.toString())).use {
            if (it.moveToFirst()) it.getInt(0) else 0
        }

    private fun item(c: Cursor) = Item(
        kind = c.getInt(0), id = c.getString(1), title = c.getString(2), img = c.getString(3),
        cid = c.getString(4), ext = c.getString(5), url = c.getString(6), extra = c.getString(7), added = c.getLong(8),
    )

    private val cols = "kind,iid,title,img,cid,ext,url,extra,added"

    /** [cid] = null for all categories. */
    fun items(pl: String, kind: Int, cid: String?, limit: Int = 30000): List<Item> {
        val out = ArrayList<Item>()
        val sql: String
        val args: Array<String>
        if (cid == null) {
            sql = "SELECT $cols FROM items WHERE pl=? AND kind=? ORDER BY pos LIMIT $limit"
            args = arrayOf(pl, kind.toString())
        } else {
            sql = "SELECT $cols FROM items WHERE pl=? AND kind=? AND cid=? ORDER BY pos LIMIT $limit"
            args = arrayOf(pl, kind.toString(), cid)
        }
        readableDatabase.rawQuery(sql, args).use { c -> while (c.moveToNext()) out.add(item(c)) }
        return out
    }

    fun item(pl: String, kind: Int, id: String): Item? =
        readableDatabase.rawQuery("SELECT $cols FROM items WHERE pl=? AND kind=? AND iid=?", arrayOf(pl, kind.toString(), id)).use {
            if (it.moveToFirst()) item(it) else null
        }

    fun search(pl: String, q: String, kind: Int, limit: Int): List<Item> {
        val out = ArrayList<Item>()
        val like = "%" + Norm.text(q).replace("%", "").replace("_", "") + "%"
        readableDatabase.rawQuery(
            "SELECT $cols FROM items WHERE pl=? AND kind=? AND norm LIKE ? ORDER BY pos LIMIT $limit",
            arrayOf(pl, kind.toString(), like),
        ).use { c -> while (c.moveToNext()) out.add(item(c)) }
        return out
    }

    // ---- favourites

    fun isFav(pl: String, kind: Int, id: String): Boolean =
        readableDatabase.rawQuery("SELECT 1 FROM favs WHERE pl=? AND kind=? AND iid=?", arrayOf(pl, kind.toString(), id)).use { it.moveToFirst() }

    /** Returns the new state. */
    fun toggleFav(pl: String, kind: Int, id: String): Boolean {
        val db = writableDatabase
        return if (isFav(pl, kind, id)) {
            db.delete("favs", "pl=? AND kind=? AND iid=?", arrayOf(pl, kind.toString(), id))
            false
        } else {
            db.execSQL("INSERT OR REPLACE INTO favs(pl,kind,iid,ts) VALUES(?,?,?,?)", arrayOf<Any>(pl, kind, id, System.currentTimeMillis()))
            true
        }
    }

    fun favorites(pl: String, kind: Int?): List<Item> {
        val out = ArrayList<Item>()
        val where = if (kind == null) "" else "AND items.kind=${kind}"
        readableDatabase.rawQuery(
            "SELECT items.kind,items.iid,items.title,items.img,items.cid,items.ext,items.url,items.extra,items.added FROM favs " +
                "JOIN items ON items.pl=favs.pl AND items.kind=favs.kind AND items.iid=favs.iid " +
                "WHERE favs.pl=? $where ORDER BY favs.ts DESC",
            arrayOf(pl),
        ).use { c -> while (c.moveToNext()) out.add(item(c)) }
        return out
    }

    fun favCount(pl: String): Int =
        readableDatabase.rawQuery("SELECT COUNT(*) FROM favs WHERE pl=?", arrayOf(pl)).use { if (it.moveToFirst()) it.getInt(0) else 0 }

    // ---- history

    fun saveHist(pl: String, h: Hist) {
        writableDatabase.execSQL(
            "INSERT OR REPLACE INTO hist(pl,key,kind,title,img,url,pos,dur,ts) VALUES(?,?,?,?,?,?,?,?,?)",
            arrayOf<Any>(pl, h.key, h.kind, h.title, h.img, h.url, h.pos, h.dur, h.ts),
        )
    }

    fun updatePos(pl: String, key: String, pos: Long, dur: Long) {
        writableDatabase.execSQL("UPDATE hist SET pos=?, dur=?, ts=? WHERE pl=? AND key=?", arrayOf<Any>(pos, dur, System.currentTimeMillis(), pl, key))
    }

    fun hist(pl: String, key: String): Hist? =
        readableDatabase.rawQuery("SELECT key,kind,title,img,url,pos,dur,ts FROM hist WHERE pl=? AND key=?", arrayOf(pl, key)).use {
            if (it.moveToFirst()) hist(it) else null
        }

    fun recent(pl: String, limit: Int): List<Hist> {
        val out = ArrayList<Hist>()
        readableDatabase.rawQuery("SELECT key,kind,title,img,url,pos,dur,ts FROM hist WHERE pl=? ORDER BY ts DESC LIMIT $limit", arrayOf(pl)).use { c ->
            while (c.moveToNext()) out.add(hist(c))
        }
        return out
    }

    fun removeHist(pl: String, key: String) {
        writableDatabase.delete("hist", "pl=? AND key=?", arrayOf(pl, key))
    }

    private fun hist(c: Cursor) = Hist(c.getString(0), c.getInt(1), c.getString(2), c.getString(3), c.getString(4), c.getLong(5), c.getLong(6), c.getLong(7))
}
