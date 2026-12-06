package com.pathtv.app.data

import android.content.Context
import com.pathtv.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Loads channel data from [BuildConfig.DATA_URL]. Every response is also written to the cache
 * folder, so the app still opens (with the last data it saw) when the network is down.
 */
class Repository(context: Context) {
    private val cacheDir = File(context.cacheDir, "data").apply { mkdirs() }
    private val json = Json { ignoreUnknownKeys = true }
    private val mutex = Mutex()
    private val memory = HashMap<String, Any>()

    suspend fun countries(): List<Country> = load("countries.json") { json.decodeFromString(it) }

    suspend fun channels(code: String): List<Channel> = load("countries/$code.json") { json.decodeFromString(it) }

    suspend fun search(): List<SearchHit> = load("search.json") { text ->
        json.parseToJsonElement(text).jsonArray.map { row ->
            val a = row as JsonArray
            SearchHit(
                id = a[0].jsonPrimitive.content,
                name = a[1].jsonPrimitive.content,
                country = a[2].jsonPrimitive.content,
                logo = a[3].jsonPrimitive.contentOrNull,
            )
        }
    }

    @Suppress("UNCHECKED_CAST")
    private suspend fun <T : Any> load(path: String, parse: (String) -> T): T = mutex.withLock {
        memory[path]?.let { return it as T }
        val value = withContext(Dispatchers.IO) {
            val file = File(cacheDir, path.replace('/', '_'))
            val text = try {
                fetch(BuildConfig.DATA_URL + path).also { file.writeText(it) }
            } catch (e: Exception) {
                if (file.exists()) file.readText() else throw e
            }
            parse(text)
        }
        memory[path] = value
        value
    }

    private fun fetch(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 10_000
        conn.readTimeout = 20_000
        try {
            if (conn.responseCode !in 200..299) error("HTTP ${conn.responseCode} for $url")
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }
}
