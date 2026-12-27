package com.example.clocarmus.library

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.example.clocarmus.ui.player.PlaylistLibrary
import java.io.*

/** Accessed on the repository's IO dispatcher, under its mutex. Schema changes require migration. */
internal class LibraryDatabase(context: Context) : SQLiteOpenHelper(context, "local-library.db", null, 2) {
    private var savedPlaylists: PlaylistLibrary? = null
    private var savedDirectories: Map<String, LibraryDirectory>? = null
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE directories (id TEXT PRIMARY KEY, payload BLOB NOT NULL)")
        db.execSQL("CREATE TABLE tracks (id TEXT PRIMARY KEY, location TEXT NOT NULL UNIQUE, payload BLOB NOT NULL)")
        createPortableTables(db)
        db.execSQL("CREATE TABLE state (id INTEGER PRIMARY KEY CHECK(id=1), version INTEGER NOT NULL, playlists BLOB NOT NULL)")
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        check(oldVersion == 1 && newVersion == 2) { "Library migration required" }
        createPortableTables(db)
    }

    private fun createPortableTables(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE portable_playlists (id TEXT PRIMARY KEY, payload BLOB NOT NULL)")
        db.execSQL("CREATE TABLE playlist_writes (id TEXT PRIMARY KEY, original BLOB NOT NULL, baseline BLOB NOT NULL, intended BLOB NOT NULL)")
    }

    fun portablePlaylists(): List<PortablePlaylist> =
        readableDatabase.rawQuery("SELECT id FROM portable_playlists", null).use { cursor ->
            buildList {
                while (cursor.moveToNext()) add(decode<PortablePlaylist>(readBlob("portable_playlists", "payload", cursor.getString(0))!!))
            }
        }

    // Keep individual cursor rows below Android's CursorWindow size even for large lists.
    private fun readBlob(table: String, column: String, id: String): ByteArray? {
        val db = readableDatabase
        val size = db.rawQuery("SELECT length($column) FROM $table WHERE id=?", arrayOf(id)).use {
            if (it.moveToFirst()) it.getInt(0) else return null
        }
        val bytes = ByteArray(size)
        val chunkSize = 128 * 1024
        for (offset in 0 until size step chunkSize) {
            db.rawQuery("SELECT substr($column, ?, ?) FROM $table WHERE id=?",
                arrayOf((offset + 1).toString(), chunkSize.toString(), id)).use {
                check(it.moveToFirst())
                it.getBlob(0).copyInto(bytes, offset)
            }
        }
        return bytes
    }

    fun playlistWrite(id: String): PlaylistWrite? =
        readBlob("playlist_writes", "original", id)?.let { original ->
            PlaylistWrite(original, checkNotNull(readBlob("playlist_writes", "baseline", id)),
                checkNotNull(readBlob("playlist_writes", "intended", id)))
        }

    fun beginPlaylistWrite(id: String, original: ByteArray, baseline: ByteArray, intended: ByteArray) {
        writableDatabase.replaceOrThrow("playlist_writes", null, ContentValues().apply {
            put("id", id)
            put("original", original)
            put("baseline", baseline)
            put("intended", intended)
        })
    }

    fun clearPlaylistWrite(id: String) {
        writableDatabase.delete("playlist_writes", "id=?", arrayOf(id))
    }
    fun records(): List<LibraryRecord> = readableDatabase.rawQuery("SELECT payload FROM tracks", null).use { cursor ->
        buildList { while (cursor.moveToNext()) add(decode<LibraryRecord>(cursor.getBlob(0))) }
    }
    fun directories(): List<LibraryDirectory> = readableDatabase.rawQuery("SELECT payload FROM directories", null).use { cursor ->
        buildList { while (cursor.moveToNext()) add(decode<LibraryDirectory>(cursor.getBlob(0))) }
    }.also { savedDirectories = it.associateBy { directory -> directory.id } }
    fun playlists(): PlaylistLibrary? = readableDatabase.rawQuery("SELECT playlists FROM state WHERE id=1", null).use {
        if (it.moveToFirst()) decode<PlaylistLibrary>(it.getBlob(0)) else null
    }.also { savedPlaylists = it }
    fun version(): Long = readableDatabase.rawQuery("SELECT version FROM state WHERE id=1", null).use { if (it.moveToFirst()) it.getLong(0) else 0 }
    fun commit(
        records: Collection<LibraryRecord>, removed: Collection<String>, playlists: PlaylistLibrary,
        directories: List<LibraryDirectory>? = null,
        portableBefore: List<PortablePlaylist> = emptyList(), portableAfter: List<PortablePlaylist> = portableBefore
    ): Long {
        val previousPortable = portableBefore.associateBy { it.id }
        val removedPortable = previousPortable.keys - portableAfter.mapTo(hashSetOf()) { it.id }
        val changedPortable = portableAfter.filter { previousPortable[it.id] != it }
        val previousPlaylists = savedPlaylists ?: playlists()
        val previousDirectories = if (directories != null) savedDirectories ?: directories().associateBy { it.id } else emptyMap()
        val nextDirectories = directories?.associateBy { it.id }
        val changedDirectories = directories.orEmpty().filter { previousDirectories[it.id] != it }
        val removedDirectories = if (nextDirectories != null) previousDirectories.keys - nextDirectories.keys else emptySet()
        if (records.isEmpty() && removed.isEmpty() && changedDirectories.isEmpty() && removedDirectories.isEmpty() && playlists == previousPlaylists && removedPortable.isEmpty() && changedPortable.isEmpty()) return version()
        val db = writableDatabase
        val next = version() + 1
        db.beginTransaction()
        try {
            removedPortable.forEach { db.delete("portable_playlists", "id=?", arrayOf(it)) }
            changedPortable.forEach { playlist ->
                db.replaceOrThrow("portable_playlists", null, ContentValues().apply {
                    put("id", playlist.id)
                    put("payload", encode(playlist))
                })
            }
            removedDirectories.forEach { db.delete("directories", "id=?", arrayOf(it)) }
            changedDirectories.forEach { directory -> db.replaceOrThrow("directories", null, ContentValues().apply {
                put("id", directory.id); put("payload", encode(directory))
            }) }
            removed.forEach { db.delete("tracks", "id=?", arrayOf(it)) }
            records.forEach { record ->
                db.replaceOrThrow("tracks", null, ContentValues().apply {
                    put("id", record.id); put("location", record.location); put("payload", encode(record))
                })
            }
            if (playlists == previousPlaylists) db.update("state", ContentValues().apply {
                put("version", next)
            }, "id=1", null)
            else db.replaceOrThrow("state", null, ContentValues().apply {
                put("id", 1); put("version", next); put("playlists", encode(playlists))
            })
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
        savedPlaylists = playlists
        if (nextDirectories != null) savedDirectories = nextDirectories
        return next
    }
}
private fun encode(value: Serializable): ByteArray = ByteArrayOutputStream().use { bytes ->
    ObjectOutputStream(bytes).use { it.writeObject(value) }; bytes.toByteArray()
}
@Suppress("UNCHECKED_CAST")
private fun <T> decode(bytes: ByteArray): T = ObjectInputStream(ByteArrayInputStream(bytes)).use { it.readObject() as T }
