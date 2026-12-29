package com.example.clocarmus.playback

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.mutableStateMapOf
import org.json.JSONArray
import org.json.JSONObject

internal enum class PodcastStatus { Unplayed, InProgress, Finished }

internal data class PodcastListening(
    val status: PodcastStatus = PodcastStatus.Unplayed,
    val position: Float = 0f,
    val timestamps: List<Int> = emptyList()
) {
    fun addTimestamp(seconds: Int): PodcastListening =
        if (seconds in timestamps) this else copy(timestamps = (timestamps + seconds).sorted())

    val resumePosition get() = if (status == PodcastStatus.InProgress) position else 0f
}

/** File IDs belong to the podcast library and survive directory changes. */
internal class PodcastHistory(context: Context) {
    private val prefs: SharedPreferences = context.getSharedPreferences("podcast-listening-v1", 0)
    private val entries = mutableStateMapOf<String, PodcastListening>()
    private var loaded = false

    fun readFromDisk(): Map<String, PodcastListening> = prefs.all.mapNotNull { (key, value) ->
        runCatching {
            val entry = JSONObject(value as String)
            val times = entry.optJSONArray("timestamps") ?: JSONArray()
            key to PodcastListening(PodcastStatus.valueOf(entry.getString("status")),
                entry.optDouble("position", 0.0).toFloat().takeIf { it.isFinite() && it >= 0 } ?: 0f,
                List(times.length()) { times.getInt(it) }.filter { it >= 0 }.distinct().sorted())
        }.getOrNull()
    }.toMap()

    fun initialize(saved: Map<String, PodcastListening>) {
        entries.putAll(saved)
        loaded = true
    }

    operator fun get(id: String?): PodcastListening = entries[id] ?: PodcastListening()

    fun update(id: String?, edit: (PodcastListening) -> PodcastListening) {
        if (!loaded || id == null) return
        val old = get(id)
        val next = edit(old)
        if (next == old) return
        entries[id] = next
        prefs.edit().putString(id, JSONObject().put("status", next.status.name)
            .put("position", next.position.toDouble()).put("timestamps", JSONArray(next.timestamps)).toString()).apply()
    }

    fun savePosition(id: String?, position: Float) = update(id) {
        if (it.status == PodcastStatus.InProgress) it.copy(position = position.coerceAtLeast(0f)) else it
    }
}
