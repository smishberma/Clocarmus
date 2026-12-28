package com.example.clocarmus.library

/**
 * One decoded string and one offset per path. Standalone comments and blank lines
 * stay in the gaps between entries. EXT metadata moves with its following path.
 * The list view keeps the schema-2 PlaylistDocument field layout readable.
 */
internal class PlaylistBlocks(val text: String) : AbstractList<PlaylistBlock>() {
    private val offsets: IntArray
    val newline: String

    init {
        var firstEnding: String? = null
        var count = 0
        forEachLine { start, end, next ->
            if (firstEnding == null && next > end) firstEnding = text.substring(end, next)
            if (isEntry(start, end)) count++
        }
        newline = firstEnding ?: "\n"
        offsets = IntArray(count)
        var index = 0
        forEachLine { start, end, _ ->
            if (isEntry(start, end)) offsets[index++] = start
        }
    }

    private inline fun forEachLine(visit: (Int, Int, Int) -> Unit) {
        var start = 0
        while (start < text.length) {
            val end = lineEnd(start)
            val next = afterEnding(end)
            visit(start, end, next)
            start = next
        }
    }

    private fun lineEnd(start: Int): Int {
        var end = start
        while (end < text.length && text[end] != '\r' && text[end] != '\n') end++
        return end
    }

    private fun afterEnding(end: Int): Int = when {
        end == text.length -> end
        text.startsWith("\r\n", end) -> end + 2
        else -> end + 1
    }

    private fun isEntry(start: Int, end: Int): Boolean {
        var first = start
        while (first < end && text[first].isWhitespace()) first++
        return first < end && text[first] != '#'
    }

    val paths = object : AbstractList<String>() {
        override val size get() = offsets.size
        override fun get(index: Int): String {
            val start = offsets[index]
            return text.substring(start, lineEnd(start)).trim().removeSurrounding("\"")
        }
    }

    override val size get() = offsets.size
    override fun get(index: Int): PlaylistBlock {
        val start = offsets[index]
        val end = lineEnd(start)
        return PlaylistBlock(listOf(PlaylistLine(text.substring(start, end), text.substring(end, afterEnding(end)))), paths[index])
    }

    private fun beforeEnding(end: Int): Int = when {
        end >= 2 && text.startsWith("\r\n", end - 2) -> end - 2
        end > 0 && (text[end - 1] == '\n' || text[end - 1] == '\r') -> end - 1
        else -> end
    }

    private fun blockStart(index: Int): Int {
        var start = offsets[index]
        while (start > 0) {
            val end = beforeEnding(start)
            var previous = end
            while (previous > 0 && text[previous - 1] != '\r' && text[previous - 1] != '\n') previous--
            val line = text.substring(previous, end).trimStart()
            if (!line.startsWith("#EXTINF:", true) && !line.startsWith("#EXTVLCOPT:", true) &&
                !line.startsWith("#EXTGRP:", true)) break
            start = previous
        }
        return start
    }

    fun appendPath(path: String): String {
        val terminated = beforeEnding(text.length) < text.length
        return buildString {
            append(text)
            if (text.isNotEmpty() && !terminated) append(newline)
            append(path)
            if (text.isEmpty() || terminated) append(newline)
        }
    }

    fun reorder(from: Int, to: Int?): String {
        require(from in indices && (to == null || to in indices))
        val first = minOf(from, to ?: from)
        val last = maxOf(from, to ?: from)
        val result = StringBuilder(text.length)
        var cursor = 0
        for (slot in first..last) {
            result.append(text, cursor, blockStart(slot))
            cursor = afterEnding(lineEnd(offsets[slot]))
            if (to == null) continue
            val entry = when {
                slot == to -> from
                from < to -> slot + 1
                else -> slot - 1
            }
            val end = lineEnd(offsets[entry])
            result.append(text, blockStart(entry), end)
            val next = afterEnding(end)
            if (next == end) result.append(newline) else result.append(text, end, next)
        }
        result.append(text, cursor, text.length)
        if (result.isNotEmpty()) {
            if (result.last() == '\n') result.setLength(result.length - 1)
            if (result.isNotEmpty() && result.last() == '\r') result.setLength(result.length - 1)
            result.append(text, beforeEnding(text.length), text.length)
        }
        return result.toString()
    }
}
