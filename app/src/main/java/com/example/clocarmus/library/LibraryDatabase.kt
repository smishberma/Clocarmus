package com.example.clocarmus.library

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.example.clocarmus.ui.player.PlaylistLibrary
import java.io.*

/** Accessed on the repository's IO dispatcher, under its mutex. Schema changes require migration. */
internal class LibraryDatabase(context: Context, name: String = "local-library.db") : SQLiteOpenHelper(context, name, null, 3) {
    private var savedPlaylists: PlaylistLibrary? = null
    private var savedDirectories: Map<String, LibraryDirectory>? = null
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE directories (id TEXT PRIMARY KEY, payload BLOB NOT NULL)")
        db.execSQL("CREATE TABLE tracks (id TEXT PRIMARY KEY, location TEXT NOT NULL UNIQUE, payload BLOB NOT NULL)")
        createPortableTables(db)
        db.execSQL("CREATE TABLE state (id INTEGER PRIMARY KEY CHECK(id=1), version INTEGER NOT NULL, playlists BLOB NOT NULL)")
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        check(newVersion == 3 && oldVersion in 1..2) { "Library migration required" }
        if (oldVersion == 1) {
            createPortableTables(db)
            return
        }
        // SQLiteOpenHelper wraps the upgrade in a transaction. Keep the existing
        // write journal and convert one legacy object graph at a time.
        db.execSQL("ALTER TABLE portable_playlists RENAME TO legacy_playlists")
        createPlaylistCache(db)
        db.rawQuery("SELECT id FROM legacy_playlists", null).use { cursor ->
            while (cursor.moveToNext()) {
                val id = cursor.getString(0)
                val old = decode<PortablePlaylist>(readBlob("legacy_playlists", "payload", id, db)!!)
                val bytes = old.document.bytes()
                val revision = playlistRevision(bytes)
                storeDocument(db, id, revision, bytes)
                storeIndex(db, IndexedPlaylist(old.source, old.uri, old.location, old.filename, old.directory,
                    revision, PlaylistMembership.from(old.trackIds), old.available, old.interruptedWrite))
            }
        }
        db.execSQL("DROP TABLE legacy_playlists")
    }

    private fun createPortableTables(db: SQLiteDatabase) {
        createPlaylistCache(db)
        db.execSQL("CREATE TABLE playlist_writes (id TEXT PRIMARY KEY, original BLOB NOT NULL, baseline BLOB NOT NULL, intended BLOB NOT NULL)")
    }

    private fun createPlaylistCache(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE portable_playlists (id TEXT PRIMARY KEY, revision TEXT NOT NULL)")
        db.execSQL("CREATE TABLE playlist_chunks (id TEXT NOT NULL, revision TEXT NOT NULL, part INTEGER NOT NULL, " +
            "payload BLOB NOT NULL, PRIMARY KEY(revision, id, part))")
        db.execSQL("CREATE INDEX playlist_chunks_by_id ON playlist_chunks(id)")
    }

    // An empty revision denotes the membership index. Nonempty revisions are the
    // exact file bytes. A scan stages one file at a time, so its peak heap does
    // not grow with the combined size of all the playlists in a source.
    fun stageDocument(id: String, revision: String, bytes: ByteArray) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            storeDocument(db, id, revision, bytes)
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    private fun storeDocument(db: SQLiteDatabase, id: String, revision: String, bytes: ByteArray) {
        val chunkSize = 128 * 1024
        val count = maxOf(1, (bytes.size + chunkSize - 1) / chunkSize)
        for (part in 0 until count) {
            val start = part * chunkSize
            db.replaceOrThrow("playlist_chunks", null, ContentValues().apply {
                put("id", id)
                put("revision", revision)
                put("part", part)
                put("payload", bytes.copyOfRange(start, minOf(start + chunkSize, bytes.size)))
            })
        }
    }

    private fun storeIndex(db: SQLiteDatabase, playlist: IndexedPlaylist) {
        db.replaceOrThrow("portable_playlists", null, ContentValues().apply {
            put("id", playlist.id)
            put("revision", playlist.revision)
        })
        db.delete("playlist_chunks", "id=? AND revision<>?", arrayOf(playlist.id, playlist.revision))
        storeDocument(db, playlist.id, "", encode(playlist))
    }

    private fun readChunks(id: String, revision: String): ByteArray {
        val db = readableDatabase
        val args = arrayOf(id, revision)
        val size = db.rawQuery("SELECT sum(length(payload)) FROM playlist_chunks WHERE id=? AND revision=?", args).use {
            check(it.moveToFirst() && !it.isNull(0)) { "Missing cached playlist" }
            it.getInt(0)
        }
        val bytes = ByteArray(size)
        db.rawQuery("SELECT payload FROM playlist_chunks WHERE id=? AND revision=? ORDER BY part", args).use {
            var offset = 0
            while (it.moveToNext()) {
                val part = it.getBlob(0)
                part.copyInto(bytes, offset)
                offset += part.size
            }
            check(offset == size)
        }
        return bytes
    }

    fun playlistBytes(playlist: IndexedPlaylist): ByteArray = readChunks(playlist.id, playlist.revision).also {
        check(playlistRevision(it) == playlist.revision) { "Cached playlist is damaged" }
    }

    fun portablePlaylists(): List<IndexedPlaylist> {
        // Recover space from a scan interrupted before its atomic index commit.
        writableDatabase.execSQL("DELETE FROM playlist_chunks WHERE revision<>'' AND NOT EXISTS " +
            "(SELECT 1 FROM portable_playlists p WHERE p.id=playlist_chunks.id AND p.revision=playlist_chunks.revision)")
        return readableDatabase.rawQuery(
            "SELECT id, payload FROM playlist_chunks WHERE revision='' ORDER BY id, part", null
        ).use { cursor ->
            buildList {
                var more = cursor.moveToFirst()
                while (more) {
                    val id = cursor.getString(0)
                    val parts = mutableListOf<InputStream>()
                    do {
                        parts.add(ByteArrayInputStream(cursor.getBlob(1)))
                        more = cursor.moveToNext()
                    } while (more && cursor.getString(0) == id)
                    val input = SequenceInputStream(java.util.Collections.enumeration(parts))
                    add(ObjectInputStream(input).use { it.readObject() as IndexedPlaylist })
                }
            }
        }
    }

    // Keep individual cursor rows below Android's CursorWindow size even for large lists.
    private fun readBlob(table: String, column: String, id: String, db: SQLiteDatabase = readableDatabase): ByteArray? {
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
        portableBefore: List<IndexedPlaylist> = emptyList(), portableAfter: List<IndexedPlaylist> = portableBefore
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
            removedPortable.forEach {
                db.delete("playlist_chunks", "id=?", arrayOf(it))
                db.delete("portable_playlists", "id=?", arrayOf(it))
            }
            changedPortable.forEach { storeIndex(db, it) }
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
