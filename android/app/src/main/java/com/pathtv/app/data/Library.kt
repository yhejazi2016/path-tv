package com.pathtv.app.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json

/** Favorites and recently watched channels, stored on the device. One shared instance. */
class Library private constructor(context: Context) {
    private val prefs = context.getSharedPreferences("library", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    private val _favorites = MutableStateFlow(read("favorites"))
    val favorites: StateFlow<List<Channel>> = _favorites.asStateFlow()

    private val _recent = MutableStateFlow(read("recent"))
    val recent: StateFlow<List<Channel>> = _recent.asStateFlow()

    var lastCountry: String?
        get() = prefs.getString("country", null)
        set(v) = prefs.edit().putString("country", v).apply()

    fun isFavorite(id: String) = _favorites.value.any { it.id == id }

    fun toggleFavorite(ch: Channel) {
        val cur = _favorites.value
        _favorites.value = if (cur.any { it.id == ch.id }) cur.filterNot { it.id == ch.id } else listOf(ch) + cur
        write("favorites", _favorites.value)
    }

    fun addRecent(ch: Channel) {
        _recent.value = (listOf(ch) + _recent.value.filterNot { it.id == ch.id }).take(30)
        write("recent", _recent.value)
    }

    private fun read(key: String): List<Channel> =
        prefs.getString(key, null)?.let { runCatching { json.decodeFromString<List<Channel>>(it) }.getOrNull() }
            ?: emptyList()

    private fun write(key: String, list: List<Channel>) =
        prefs.edit().putString(key, json.encodeToString(list)).apply()

    companion object {
        @Volatile private var instance: Library? = null
        fun get(context: Context) = instance ?: synchronized(this) {
            instance ?: Library(context.applicationContext).also { instance = it }
        }
    }
}
