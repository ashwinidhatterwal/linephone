package com.bsnlvoip.dialer

import android.content.Context

/**
 * Lightweight store for pinned Favorite contacts and keypad Speed Dial slots (2..9).
 */
object FavoritesStore {

    private const val PREFS = "landlinefi_favorites"
    private const val KEY_FAVS = "pinned_ids"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun getFavoriteIds(context: Context): Set<String> =
        prefs(context).getStringSet(KEY_FAVS, emptySet())?.toSet() ?: emptySet()

    fun isFavorite(context: Context, contactId: String): Boolean =
        getFavoriteIds(context).contains(contactId)

    fun toggleFavorite(context: Context, contactId: String): Boolean {
        val current = getFavoriteIds(context).toMutableSet()
        val nowFav = if (current.contains(contactId)) {
            current.remove(contactId)
            false
        } else {
            current.add(contactId)
            true
        }
        prefs(context).edit().putStringSet(KEY_FAVS, current).apply()
        return nowFav
    }

    fun setSpeedDial(context: Context, digit: Char, name: String, number: String) {
        if (digit !in '2'..'9') return
        prefs(context).edit()
            .putString("sd_name_$digit", name)
            .putString("sd_num_$digit", number)
            .apply()
    }

    fun clearSpeedDial(context: Context, digit: Char) {
        prefs(context).edit()
            .remove("sd_name_$digit")
            .remove("sd_num_$digit")
            .apply()
    }

    fun getSpeedDial(context: Context, digit: Char): Pair<String, String>? {
        val p = prefs(context)
        val num = p.getString("sd_num_$digit", null) ?: return null
        val name = p.getString("sd_name_$digit", num) ?: num
        return name to num
    }

    fun hasSpeedDial(context: Context, digit: Char): Boolean =
        prefs(context).contains("sd_num_$digit")
}
