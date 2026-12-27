package com.example.clocarmus.library

import java.io.Serializable
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.util.Locale

internal fun isPlaylistFile(name: String) = name.substringAfterLast('.', "").lowercase(Locale.ROOT) in setOf("m3u", "m3u8")

internal data class PlaylistLine(val text: String, val ending: String) : Serializable
internal data class PlaylistBlock(val lines: List<PlaylistLine>, val path: String? = null) : Serializable
internal data class PlaylistDocument(
    val blocks: List<PlaylistBlock>, val encoding: String, val bom: List<Byte>, val newline: String
) : Serializable {
    val paths get() = blocks.mapNotNull { it.path }

    fun append(path: String): PlaylistDocument {
        val ending = if (blocks.lastOrNull()?.lines?.lastOrNull()?.ending == "") "" else newline
        return copy(blocks = blocks + PlaylistBlock(listOf(PlaylistLine(path, ending)), path.removeSurrounding("\"")))
    }

    fun remove(index: Int): PlaylistDocument {
        val remaining = blocks.toMutableList().apply { removeAt(blockIndex(index)) }
        return withOrder(remaining)
    }

    fun move(from: Int, to: Int): PlaylistDocument {
        val positions = blocks.indices.filter { blocks[it].path != null }
        val entries = positions.map(blocks::get).toMutableList()
        entries.add(to, entries.removeAt(from))
        val result = blocks.toMutableList()
        positions.forEachIndexed { index, position -> result[position] = entries[index] }
        return withOrder(result)
    }

    private fun withOrder(result: MutableList<PlaylistBlock>): PlaylistDocument {
        if (result.isNotEmpty()) {
            val lastEnding = blocks.last().lines.last().ending
            val last = result.last()
            result[result.lastIndex] = last.copy(lines = last.lines.dropLast(1) + last.lines.last().copy(ending = lastEnding))
        }
        return copy(blocks = result)
    }

    fun bytes(): ByteArray {
        val lines = blocks.flatMap { it.lines }
        val text = buildString {
            lines.forEachIndexed { index, line ->
                append(line.text)
                append(line.ending.ifEmpty { if (index < lines.lastIndex) newline else "" })
            }
        }
        val encoded = Charset.forName(encoding).newEncoder().encode(CharBuffer.wrap(text))
        return bom.toByteArray() + ByteArray(encoded.remaining()).also { encoded.get(it) }
    }

    private fun blockIndex(entry: Int) = blocks.indices.filter { blocks[it].path != null }[entry]

    companion object {
        fun parse(bytes: ByteArray, filename: String): PlaylistDocument {
            fun starts(vararg signature: Int) = signature.indices.all { it < bytes.size && bytes[it].toInt() and 255 == signature[it] }
            val (firstEncoding, bomSize) = when {
                starts(0xEF, 0xBB, 0xBF) -> "UTF-8" to 3
                starts(0xFF, 0xFE) -> "UTF-16LE" to 2
                starts(0xFE, 0xFF) -> "UTF-16BE" to 2
                else -> "UTF-8" to 0
            }
            fun decode(encoding: String) = Charset.forName(encoding).newDecoder()
                .decode(ByteBuffer.wrap(bytes, bomSize, bytes.size - bomSize)).toString()
            val (text, encoding) = try {
                decode(firstEncoding) to firstEncoding
            } catch (exception: CharacterCodingException) {
                if (bomSize != 0 || filename.endsWith(".m3u8", true)) throw exception
                try { decode("windows-1252") to "windows-1252" }
                catch (_: CharacterCodingException) { decode("ISO-8859-1") to "ISO-8859-1" }
            }
            require('\u0000' !in text) { "Unsupported playlist encoding" }
            val blocks = mutableListOf<PlaylistBlock>()
            val metadata = mutableListOf<PlaylistLine>()
            var newline: String? = null
            var start = 0
            val endings = Regex("\\r\\n|\\r|\\n")
            fun line(body: String, ending: String) {
                val raw = PlaylistLine(body, ending)
                val trimmed = body.trim()
                when {
                    trimmed.startsWith("#EXTINF:", true) || trimmed.startsWith("#EXTVLCOPT:", true) ||
                        trimmed.startsWith("#EXTGRP:", true) -> metadata += raw
                    trimmed.isEmpty() || trimmed.startsWith("#") -> {
                        metadata.forEach { blocks += PlaylistBlock(listOf(it)) }
                        metadata.clear()
                        blocks += PlaylistBlock(listOf(raw))
                    }
                    else -> {
                        blocks += PlaylistBlock(metadata.toList() + raw, trimmed.removeSurrounding("\""))
                        metadata.clear()
                    }
                }
            }
            for (match in endings.findAll(text)) {
                line(text.substring(start, match.range.first), match.value)
                if (newline == null) newline = match.value
                start = match.range.last + 1
            }
            if (start < text.length) line(text.substring(start), "")
            metadata.forEach { blocks += PlaylistBlock(listOf(it)) }
            return PlaylistDocument(blocks, encoding, bytes.take(bomSize), newline ?: "\n")
        }
    }
}

// A provider document identity includes its authority and, for external storage,
// the volume. Different grants to the same document keep one playlist identity.
// Retain the persisted prefix for files already indexed by earlier versions.
internal fun portablePlaylistId(location: String) = "usb:$location"

internal data class PortablePlaylist(
    val source: String, val uri: String, val location: String, val filename: String,
    val directory: LibraryPath, val document: PlaylistDocument, val trackIds: List<String?>,
    val available: Boolean = true, val interruptedWrite: Boolean = false
) : Serializable {
    val id get() = portablePlaylistId(location)
    val name get() = filename.substringBeforeLast('.')
}

/** Only the platform external-storage provider defines document IDs as volume-relative paths. */
internal data class PlaylistRoot(val volume: String, val directories: List<String>, val volumeRelative: Boolean = true)
internal data class PlaylistTrackPath(val root: PlaylistRoot, val path: List<String>, val trackId: String)

private val windowsAbsolute = Regex("^[A-Za-z]:/")
private val otherAbsolute = Regex("^[A-Za-z][A-Za-z0-9+.-]*:")

internal class PlaylistPaths(paths: List<PlaylistTrackPath>) {
    private val indexed = paths.groupBy { it.root.volume to (it.root.directories + it.path).foldCase() }

    fun resolve(root: PlaylistRoot, directory: List<String>, entry: String): String? {
        val windows = windowsAbsolute.containsMatchIn(entry.replace('\\', '/'))
        val full = playlistEntryPath(root, directory, entry) ?: return null
        val matches = indexed[root.volume to full.foldCase()].orEmpty()
        val exact = if (windows) emptyList() else matches.filter { it.root.directories + it.path == full }
        return (exact.ifEmpty { matches }).map { it.trackId }.distinct().singleOrNull()
    }

    fun relative(root: PlaylistRoot, directory: List<String>, trackId: String, candidates: List<PlaylistTrackPath>): String? {
        val parent = root.directories + directory
        return candidates.asSequence().filter { it.root.volume == root.volume && it.trackId == trackId }
            .map { it.root.directories + it.path }
            .mapNotNull { path -> relativePlaylistReference(parent, path) }
            .filter { resolve(root, directory, it.removeSurrounding("\"")) == trackId }
            .minByOrNull { it.length }
    }
}

private fun playlistEntryPath(root: PlaylistRoot, directory: List<String>, entry: String): List<String>? {
    val path = entry.replace('\\', '/')
    val windows = windowsAbsolute.containsMatchIn(path)
    if (path.startsWith("//") || (!windows && otherAbsolute.containsMatchIn(path))) return null
    val absolute = windows || path.startsWith('/')
    if (absolute && !root.volumeRelative) return null
    val components = if (windows) path.substring(3) else path
    return normalizePlaylistPath(if (absolute) emptyList() else root.directories + directory, components)
}

private fun relativePlaylistReference(parent: List<String>, path: List<String>): String? {
    if (path.any { it.any { char -> char == '\r' || char == '\n' || char == '\\' } }) return null
    val shared = parent.zip(path).takeWhile { (left, right) -> left == right }.size
    val relative = (List(parent.size - shared) { ".." } + path.drop(shared)).joinToString("/")
    return relative.takeIf { it.isNotEmpty() }?.let(::playlistReference)
}

private fun playlistReference(path: String): String {
    val reference = if (path.startsWith('#') || otherAbsolute.containsMatchIn(path) || path.startsWith('"')) "./$path" else path
    return if (reference != reference.trim()) "\"$reference\"" else reference
}

internal fun exportTrackReference(
    destination: PlaylistRoot?, track: LibraryRecord?, roots: Map<String, PlaylistRoot>,
    source: PlaylistRoot? = null, directory: List<String> = emptyList(), original: String? = null
): String {
    val paths = track?.let { record ->
        record.paths.mapNotNull { path -> roots[path.source]?.let { it to (path.names + record.filename) } }
    }.orEmpty()
    val relative = paths.mapNotNull { (root, path) ->
        if (root.volume == destination?.volume) relativePlaylistReference(destination.directories, root.directories + path)
        else null
    }.minByOrNull { it.length }
    if (relative != null) return relative
    val fallback = paths.firstNotNullOfOrNull { (_, path) -> relativePlaylistReference(emptyList(), path) }
    if (fallback != null) return fallback

    // A missing entry can still be rebased from its last known directory.
    if (source != null && original != null) {
        val full = playlistEntryPath(source, directory, original)
        if (full != null) {
            if (source.volume == destination?.volume) {
                relativePlaylistReference(destination.directories, full)?.let { return it }
            }
            if (full.take(source.directories.size) == source.directories) {
                relativePlaylistReference(emptyList(), full.drop(source.directories.size))?.let { return it }
            }
        }
        // Keep opaque references intact when no trustworthy path can be derived.
        return if (original.startsWith('#') || original.startsWith('"') || original != original.trim()) "\"$original\"" else original
    }
    error("A track has no exportable library path.")
}

private fun List<String>.foldCase() = map { it.lowercase(Locale.ROOT) }

private fun normalizePlaylistPath(base: List<String>, path: String): List<String>? {
    val result = base.toMutableList()
    for (part in path.split('/')) when (part) {
        "", "." -> Unit
        ".." -> if (result.isEmpty()) return null else result.removeAt(result.lastIndex)
        else -> result += part
    }
    return result.takeIf { it.isNotEmpty() }
}

internal class PlaylistWrite(original: ByteArray, baseline: ByteArray, intended: ByteArray) {
    val original = original
    private val baseline = baseline
    private val intended = intended

    fun isInterrupted(current: ByteArray): Boolean = !current.contentEquals(original) &&
        (current.contentEquals(baseline) || looksLikeInterruptedWrite(current, baseline, intended))
}

private fun looksLikeInterruptedWrite(current: ByteArray, original: ByteArray, intended: ByteArray): Boolean {
    if (current.contentEquals(original) || current.contentEquals(intended)) return false
    // A sequential in-place write leaves a prefix of the new bytes and, when
    // interrupted before truncation, a suffix of the original at the same offset.
    var prefix = 0
    while (prefix < minOf(current.size, intended.size) && current[prefix] == intended[prefix]) prefix++
    return prefix == current.size || (current.size == original.size &&
        (prefix until current.size).all { current[it] == original[it] })
}

internal sealed interface PortablePlaylistEdit {
    val playlist: PortablePlaylist
    val source get() = playlist.source
    data class Add(override val playlist: PortablePlaylist, val trackId: String) : PortablePlaylistEdit
    data class Remove(override val playlist: PortablePlaylist, val index: Int) : PortablePlaylistEdit
    data class Move(override val playlist: PortablePlaylist, val from: Int, val to: Int) : PortablePlaylistEdit
    data class Delete(override val playlist: PortablePlaylist) : PortablePlaylistEdit
    data class Restore(override val playlist: PortablePlaylist) : PortablePlaylistEdit
}
