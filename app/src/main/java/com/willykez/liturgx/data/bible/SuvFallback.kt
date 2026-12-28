package com.willykez.liturgx.data.bible

import android.content.Context
import com.willykez.liturgx.data.lectionary.VersePart
import org.json.JSONObject

/** Ready-made passages keyed by lectionary citation; covers the Deuterocanon. */
object SuvFallback {
    @Volatile private var cache: JSONObject? = null

    private fun data(c: Context) = cache ?: synchronized(this) {
        cache ?: JSONObject(c.assets.open("verses_suv.json").bufferedReader().use { it.readText() })
            .also { cache = it }
    }

    fun isDeutero(c: Context, citation: String): Boolean {
        val note = data(c).optJSONObject(citation.trim())?.optString("note").orEmpty()
        return "Deuteroka" in note || "Kikatoliki" in note
    }

    fun passage(c: Context, citation: String): BiblePassage? {
        val rows = data(c).optJSONObject(citation.trim())?.optJSONArray("v") ?: return null
        var last = -1
        val verses = (0 until rows.length()).map { i ->
            val r = rows.getJSONObject(i)
            val chapter = r.optString("c").takeWhile(Char::isDigit).toIntOrNull() ?: 0
            val verse = r.optString("v").takeWhile(Char::isDigit).toIntOrNull() ?: 0
            val newRange = verse != last + 1
            last = verse
            BibleVerse(chapter = chapter, verse = verse, text = r.getString("t"),
                startsNewRange = newRange, isPoetic = false, part = VersePart.ALL)
        }
        if (verses.isEmpty()) return null
        return BiblePassage(rows.getJSONObject(0).getString("b"), citation, verses, false)
    }
}
