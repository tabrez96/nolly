package com.nolwidget

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Cards, kept in the app's private storage only. */
class CardStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("nol", Context.MODE_PRIVATE)

    fun cards(): List<Card> = synchronized(lock) {
        val a = JSONArray(prefs.getString("cards", "[]"))
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            Card(
                o.getString("id"), o.getString("name"), o.getString("tag"),
                if (o.has("fils")) o.getLong("fils") else null,
                if (o.has("at")) o.getLong("at") else null,
            )
        }
    }

    fun put(card: Card) = edit { list ->
        if (list.any { it.id == card.id }) list.map { if (it.id == card.id) card else it } else list + card
    }

    fun remove(id: String) = edit { list -> list.filterNot { it.id == id } }

    /** Moves a card up (-1) or down (+1). The widget shows cards in this order. */
    fun move(id: String, by: Int) = edit { list ->
        val from = list.indexOfFirst { it.id == id }
        val to = from + by
        if (from < 0 || to !in list.indices) list
        else list.toMutableList().apply { add(to, removeAt(from)) }
    }

    /**
     * Changes a card only if it still exists with the same tag, so a late result cannot undo an edit.
     * Returns whether it did.
     */
    fun update(id: String, tagId: String, change: (Card) -> Card): Boolean {
        var found = false
        edit { list -> list.map { if (it.id == id && it.tagId == tagId) change(it).also { found = true } else it } }
        return found
    }

    private fun edit(change: (List<Card>) -> List<Card>) = synchronized(lock) {
        val a = JSONArray()
        change(cards()).forEach { c ->
            a.put(JSONObject().put("id", c.id).put("name", c.name).put("tag", c.tagId)
                .putOpt("fils", c.balanceFils).putOpt("at", c.updatedAt))
        }
        prefs.edit().putString("cards", a.toString()).apply()
    }

    companion object { private val lock = Any() }
}
