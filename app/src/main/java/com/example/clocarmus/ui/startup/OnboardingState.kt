package com.example.clocarmus.ui.startup

import android.content.SharedPreferences
import com.example.clocarmus.library.FolderFilter
import org.json.JSONArray
import org.json.JSONObject

/** Storage grants are deliberately separate from the player's sample folder IDs. */
internal data class OnboardingFolder(val uri: String, val name: String, val location: String)
internal data class OnboardingState(
    val completed: Boolean = false,
    val folders: List<OnboardingFolder> = emptyList(),
    val exclusions: Set<String> = emptySet(),
    val step: WelcomePage = WelcomePage.Welcome,
    val resetPending: Boolean = false,
    val initialSelectionSkipped: Boolean = false
) {
    // Back changes the visible page without undoing completed acknowledgements.
    fun advancingTo(page: WelcomePage) = copy(step = if (page.ordinal > step.ordinal) page else step)
    fun add(folder: OnboardingFolder) = copy(folders = if (folders.any { it.uri == folder.uri })
        folders.map { if (it.uri == folder.uri) folder else it } else folders + folder)
    fun remove(uri: String) = copy(folders = folders.filterNot { it.uri == uri },
        exclusions = exclusions.filterNot { it == uri || it.startsWith("$uri/") }.toSet())
}

internal fun loadOnboarding(prefs: SharedPreferences): OnboardingState {
    val folders = runCatching {
        val array = JSONArray(prefs.getString("folders", "[]"))
        (0 until array.length()).map { index -> array.getJSONObject(index).let {
            OnboardingFolder(it.getString("uri"), it.getString("name"), it.getString("location"))
        } }
    }.getOrDefault(emptyList())
    return OnboardingState(prefs.getBoolean("completed", false), folders,
        prefs.getStringSet("exclusions", emptySet())!!.toSet(),
        WelcomePage.entries.firstOrNull { it.name == prefs.getString("step", null) } ?: WelcomePage.Welcome, prefs.getBoolean("resetPending", false),
        prefs.getBoolean("initialSelectionSkipped", false))
}

/** Called on IO; completion is only published after a successful durable write. */
internal fun saveOnboarding(prefs: SharedPreferences, state: OnboardingState) = synchronized(prefs) {
    val array = JSONArray()
    state.folders.forEach { array.put(JSONObject().put("uri", it.uri).put("name", it.name).put("location", it.location)) }
    val editor = prefs.edit()
    if (state.resetPending || loadOnboarding(prefs).folders.firstOrNull()?.uri != state.folders.firstOrNull()?.uri) {
        editor.remove(FolderFilter.PREFERENCE_KEY)
    }
    check(editor.putBoolean("completed", state.completed).putString("folders", array.toString())
        .putStringSet("exclusions", state.exclusions).putString("step", state.step.name).putBoolean("resetPending", state.resetPending)
        .putBoolean("initialSelectionSkipped", state.initialSelectionSkipped).commit()) { "Could not save setup. Please try again." }
}
