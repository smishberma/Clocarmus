package com.example.clocarmus.ui.player

internal const val DRAWER_COLUMNS = 4
internal const val DRAWER_APPS_PER_PAGE = DRAWER_COLUMNS * 3
internal const val DRAWER_PINS_PER_PAGE = DRAWER_COLUMNS

internal fun drawerPageCount(size: Int, capacity: Int): Int = maxOf(1, (size + capacity - 1) / capacity)

internal fun drawerPageRange(page: Int, size: Int, capacity: Int): IntRange {
    val start = page * capacity
    return start until minOf(start + capacity, size)
}

internal fun toggleDrawerPin(pins: List<String>, identity: String): List<String> =
    if (identity in pins) pins - identity else pins + identity

internal fun reconcileDrawerPinOrder(draft: List<String>, saved: List<String>): List<String> {
    val savedIds = saved.toHashSet()
    val draftIds = draft.toHashSet()
    return draft.filter { it in savedIds } + saved.filterNot { it in draftIds }
}

internal data class DrawerPin<App : Any>(val identity: String, val app: App?)

internal fun <App : Any> resolveDrawerPins(pins: List<String>, appsById: Map<String, App>): List<DrawerPin<App>> =
    pins.map { identity -> DrawerPin(identity, appsById[identity]) }

internal fun drawerNameMatches(label: String, query: String): Boolean = label.contains(query, ignoreCase = true)
