package com.example.clocarmus.library

import com.example.clocarmus.ui.player.FolderEntry
import com.example.clocarmus.ui.player.FolderTree
import org.json.JSONArray
import org.json.JSONObject

/** Keys are chains of opaque folder IDs relative to the selected root. */
internal data class FolderFilter(
    val source: String? = null,
    val enabled: Boolean = false,
    val rootChecked: Boolean = true,
    val overrides: Map<List<String>, Boolean> = emptyMap()
) {
    fun checked(path: List<String>): Boolean {
        for (length in path.size downTo 1) {
            overrides[path.subList(0, length)]?.let { return it }
        }
        return rootChecked
    }

    fun checkBranch(path: List<String>, checked: Boolean): FolderFilter {
        if (path.isEmpty()) return copy(rootChecked = checked, overrides = emptyMap())
        val retained = overrides.filterKeys { it.size < path.size || it.subList(0, path.size) != path }
        return copy(overrides = if (checked == checked(path.dropLast(1))) retained else retained + (path.toList() to checked))
    }

    fun includes(path: LibraryPath): Boolean = !enabled || (path.source == source && checked(path.directories))

    fun encode(): String = JSONObject()
        .put("source", source)
        .put("enabled", enabled)
        .put("rootChecked", rootChecked)
        .put("overrides", JSONArray().apply {
            overrides.forEach { (path, checked) -> put(JSONObject().put("path", JSONArray(path)).put("checked", checked)) }
        }).toString()

    companion object {
        const val PREFERENCE_KEY = "folderFilter"

        fun decode(value: String?): FolderFilter? = value?.let {
            runCatching {
                val json = JSONObject(it)
                val list = json.getJSONArray("overrides")
                FolderFilter(json.optString("source").ifEmpty { null }, json.getBoolean("enabled"),
                    json.getBoolean("rootChecked"), buildMap {
                        for (index in 0 until list.length()) {
                            val entry = list.getJSONObject(index)
                            val path = entry.getJSONArray("path")
                            put(List(path.length(), path::getString), entry.getBoolean("checked"))
                        }
                    })
            }.getOrNull()
        }
    }
}

internal data class FilterFolder(val entry: FolderEntry, val path: LibraryPath)

internal fun folderFilterPaths(entries: Collection<FolderEntry>): List<FilterFolder> {
    val folders = entries.filter { it.directory }
    val children = folders.groupBy { it.parent }
    return buildList {
        fun visit(folder: FolderEntry, path: LibraryPath) {
            add(FilterFolder(folder, path))
            children[folder.id].orEmpty().forEach {
                visit(it, LibraryPath(path.source, path.directories + it.id, path.names + it.name))
            }
        }
        children[null].orEmpty().forEach { visit(it, LibraryPath(it.id, emptyList(), emptyList())) }
    }
}

internal fun filteredFolderTree(
    folders: List<FilterFolder>,
    tracks: List<FolderEntry>,
    filter: FolderFilter,
    exclusions: Set<String>
): FolderTree {
    val visible = hashSetOf<String>()
    folders.forEach { (_, path) ->
        if (filter.includes(path) && path.directories.none(exclusions::contains)) {
            visible.add(path.source)
            visible.addAll(path.directories)
        }
    }
    return FolderTree(folders.map { it.entry }.filter { it.id in visible } + tracks.filter { it.parent in visible })
}
