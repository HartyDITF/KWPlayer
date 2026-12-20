package fyi.kiyori.modernmediaplayer

import android.content.Context
import android.Manifest
import android.content.ContentUris
import android.content.pm.PackageManager
import android.database.Cursor
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import android.net.Uri
import android.provider.DocumentsContract
import org.json.JSONArray
import org.json.JSONObject
import java.util.ArrayDeque
import fyi.kiyori.modernmediaplayer.data.database.KwDatabase
import fyi.kiyori.modernmediaplayer.data.database.MediaEntity
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.Dispatchers

data class LocalMediaItem(
    val uri: Uri,
    val name: String,
    val mimeType: String,
    val size: Long,
    val modified: Long,
    /** Folder path relative to the storage root, e.g. "Movies/Anime". Empty when unknown. */
    val folder: String = "",
    val title: String = "",
    val artist: String = "",
    val album: String = ""
) {
    val isVideo: Boolean get() = mimeType.startsWith("video/")
    val isAudio: Boolean get() = mimeType.startsWith("audio/")
}

object MediaLibrary {
    private const val PREFS = "kw_player_library"
    private const val FOLDERS = "folders"
    private const val ITEMS = "items"
    private const val FAVORITES = "favorites"
    private const val HISTORY = "history"

    fun folders(context: Context): Set<String> =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getStringSet(FOLDERS, emptySet())?.toSet() ?: emptySet()

    fun addFolder(context: Context, uri: Uri) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val values = prefs.getStringSet(FOLDERS, emptySet())?.toMutableSet() ?: mutableSetOf()
        values.add(uri.toString())
        prefs.edit().putStringSet(FOLDERS, values).apply()
    }

    fun folderLabel(uri: String): String = runCatching {
        DocumentsContract.getTreeDocumentId(Uri.parse(uri))
            .substringAfterLast(':')
            .substringAfterLast('/')
            .ifBlank { "Папка" }
    }.getOrDefault("Папка")

    fun isInFolder(itemUri: Uri, folderUri: String): Boolean = runCatching {
        DocumentsContract.getTreeDocumentId(itemUri) ==
            DocumentsContract.getTreeDocumentId(Uri.parse(folderUri))
    }.getOrDefault(false)

    fun removeFolder(context: Context, uri: String) {
        val treeUri = Uri.parse(uri)
        context.contentResolver.persistedUriPermissions
            .firstOrNull { it.uri == treeUri }
            ?.let { permission ->
                var flags = 0
                if (permission.isReadPermission) flags = flags or android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                if (permission.isWritePermission) flags = flags or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                if (flags != 0) {
                    runCatching { context.contentResolver.releasePersistableUriPermission(treeUri, flags) }
                }
            }

        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val values = prefs.getStringSet(FOLDERS, emptySet())?.toMutableSet() ?: mutableSetOf()
        values.remove(uri)
        prefs.edit().putStringSet(FOLDERS, values).apply()
    }

    private const val DEVICE_SCAN = "device_scan"

    /** True when the user chose "all video and music on this phone" instead of picking folders. */
    fun deviceScanEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(DEVICE_SCAN, false)

    fun setDeviceScanEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(DEVICE_SCAN, enabled).apply()
    }

    fun devicePermissions(): Array<String> =
        if (Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_AUDIO)
        else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)

    fun hasDeviceAccess(context: Context): Boolean =
        devicePermissions().all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }

    /** Every video and music file known to Android's media index, without choosing folders. */
    fun scanDevice(context: Context): List<LocalMediaItem> {
        val resolver = context.contentResolver
        val result = ArrayList<LocalMediaItem>()
        val folderColumn = if (Build.VERSION.SDK_INT >= 29) MediaStore.MediaColumns.RELATIVE_PATH else MediaStore.MediaColumns.DATA
        val storageRoot = android.os.Environment.getExternalStorageDirectory().absolutePath
        fun query(collection: Uri, selection: String?, defaultMime: String, audio: Boolean) {
            val projection = buildList {
                add(MediaStore.MediaColumns._ID)
                add(MediaStore.MediaColumns.DISPLAY_NAME)
                add(MediaStore.MediaColumns.MIME_TYPE)
                add(MediaStore.MediaColumns.SIZE)
                add(MediaStore.MediaColumns.DATE_MODIFIED)
                add(folderColumn)
                if (audio) {
                    add(MediaStore.Audio.AudioColumns.TITLE)
                    add(MediaStore.Audio.AudioColumns.ARTIST)
                    add(MediaStore.Audio.AudioColumns.ALBUM)
                }
            }.toTypedArray()
            try {
                resolver.query(collection, projection, selection, null, null)?.use { rows ->
                    val idCol = rows.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                    val nameCol = rows.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
                    val mimeCol = rows.getColumnIndexOrThrow(MediaStore.MediaColumns.MIME_TYPE)
                    val sizeCol = rows.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
                    val dateCol = rows.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_MODIFIED)
                    val folderCol = rows.getColumnIndex(folderColumn)
                    val titleCol = if (audio) rows.getColumnIndex(MediaStore.Audio.AudioColumns.TITLE) else -1
                    val artistCol = if (audio) rows.getColumnIndex(MediaStore.Audio.AudioColumns.ARTIST) else -1
                    val albumCol = if (audio) rows.getColumnIndex(MediaStore.Audio.AudioColumns.ALBUM) else -1
                    fun tag(col: Int): String =
                        if (col < 0) "" else rows.getString(col).orEmpty().trim().takeIf { it.isNotEmpty() && it != "<unknown>" } ?: ""
                    while (rows.moveToNext()) {
                        val name = rows.getString(nameCol) ?: continue
                        val mime = rows.getString(mimeCol)?.takeIf { it.isNotBlank() } ?: defaultMime
                        val rawFolder = if (folderCol >= 0) rows.getString(folderCol).orEmpty() else ""
                        val folder = if (Build.VERSION.SDK_INT >= 29) rawFolder.trim('/')
                        else rawFolder.substringBeforeLast('/', "").removePrefix(storageRoot).trim('/')
                        result += LocalMediaItem(
                            ContentUris.withAppendedId(collection, rows.getLong(idCol)),
                            name, mime, rows.getLong(sizeCol), rows.getLong(dateCol) * 1000L,
                            folder, tag(titleCol), tag(artistCol), tag(albumCol)
                        )
                    }
                }
            } catch (_: SecurityException) {
                // Permission was revoked in system settings.
            } catch (_: Exception) {
                // A broken media index must not stop the rest of the scan.
            }
        }
        query(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, null, "video/*", audio = false)
        query(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            "${MediaStore.Audio.AudioColumns.IS_RINGTONE} = 0 AND ${MediaStore.Audio.AudioColumns.IS_NOTIFICATION} = 0 AND ${MediaStore.Audio.AudioColumns.IS_ALARM} = 0",
            "audio/*",
            audio = true
        )
        return result
    }

    fun scan(context: Context): List<LocalMediaItem> {
        val resolver = context.contentResolver
        val found = LinkedHashMap<String, LocalMediaItem>()
        // Files already found through the media index are not added a second time from a folder.
        val seen = HashSet<String>()
        if (deviceScanEnabled(context) && hasDeviceAccess(context)) {
            scanDevice(context).forEach { item ->
                found[item.uri.toString()] = item
                seen += "${item.name}|${item.size}"
            }
        }
        val queue = ArrayDeque<DirNode>()
        folders(context).forEach { raw ->
            runCatching {
                val treeUri = Uri.parse(raw)
                val rootId = DocumentsContract.getTreeDocumentId(treeUri)
                queue.add(DirNode(treeUri, rootId, 0, rootId.substringAfter(':', "").trim('/')))
            }
        }
        val visited = HashSet<String>()
        while (queue.isNotEmpty()) {
            val (treeUri, parentId, depth, path) = queue.removeFirst()
            if (depth > 32 || !visited.add("$treeUri|$parentId")) continue
            val childrenUri = runCatching {
                DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentId)
            }.getOrNull() ?: continue
            var cursor: Cursor? = null
            try {
                cursor = resolver.query(
                    childrenUri,
                    arrayOf(
                        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                        DocumentsContract.Document.COLUMN_MIME_TYPE,
                        DocumentsContract.Document.COLUMN_SIZE,
                        DocumentsContract.Document.COLUMN_LAST_MODIFIED
                    ),
                    null, null, null
                )
                cursor?.use { rows ->
                    val idCol = rows.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val nameCol = rows.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    val mimeCol = rows.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                    val sizeCol = rows.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                    val modifiedCol = rows.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                    while (rows.moveToNext()) {
                        if (idCol < 0 || nameCol < 0 || mimeCol < 0) continue
                        val id = rows.getString(idCol) ?: continue
                        val name = rows.getString(nameCol) ?: continue
                        val mime = rows.getString(mimeCol) ?: ""
                        val childUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, id)
                        if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                            queue.add(DirNode(treeUri, id, depth + 1, if (path.isEmpty()) name else "$path/$name"))
                        } else if (mime.startsWith("video/") || mime.startsWith("audio/")) {
                            val size = if (sizeCol >= 0 && !rows.isNull(sizeCol)) rows.getLong(sizeCol) else 0L
                            if (seen.contains("$name|$size")) continue
                            found[childUri.toString()] = LocalMediaItem(
                                childUri, name, mime, size,
                                if (modifiedCol >= 0 && !rows.isNull(modifiedCol)) rows.getLong(modifiedCol) else 0L,
                                path
                            )
                        }
                    }
                }
            } catch (_: SecurityException) {
                // Folder access can be revoked by the user.
            } catch (_: Exception) {
                // An unavailable provider must not stop scanning other selected folders.
            } finally {
                cursor?.close()
            }
        }
        val result = found.values.sortedBy { it.name.lowercase() }
        saveItems(context, result)
        runCatching { runBlocking(Dispatchers.IO) { KwDatabase.get(context).mediaDao().upsertAll(result.map { it.toEntity() }) } }
        return result
    }

    fun loadItems(context: Context): List<LocalMediaItem> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(ITEMS, null)
            ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val item = array.getJSONObject(i)
                    add(LocalMediaItem(
                        Uri.parse(item.getString("uri")),
                        item.getString("name"),
                        item.getString("mime"),
                        item.optLong("size"),
                        item.optLong("modified"),
                        item.optString("folder"),
                        item.optString("title"),
                        item.optString("artist"),
                        item.optString("album")
                    ))
                }
            }
        }.getOrDefault(emptyList())
    }

    suspend fun loadFromRoom(context: Context): List<LocalMediaItem> = KwDatabase.get(context).mediaDao().getAll().map { it.toLocalMediaItem() }

    suspend fun saveToRoom(context: Context, items: List<LocalMediaItem>) {
        KwDatabase.get(context).mediaDao().upsertAll(items.map { it.toEntity() })
    }

    private fun LocalMediaItem.toEntity() = MediaEntity(uri.toString(), name, mimeType, size, modified, folder = folder, title = title, artist = artist, album = album)
    private fun MediaEntity.toLocalMediaItem() = LocalMediaItem(Uri.parse(uri), name, mimeType, size, modified, folder, title, artist, album)

    private data class DirNode(val tree: Uri, val id: String, val depth: Int, val path: String)

    private fun saveItems(context: Context, items: List<LocalMediaItem>) {
        val array = JSONArray()
        items.forEach { item ->
            array.put(JSONObject()
                .put("uri", item.uri.toString())
                .put("name", item.name)
                .put("mime", item.mimeType)
                .put("size", item.size)
                .put("modified", item.modified)
                .put("folder", item.folder)
                .put("title", item.title)
                .put("artist", item.artist)
                .put("album", item.album))
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(ITEMS, array.toString()).apply()
    }

    fun favorites(context: Context): Set<String> =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getStringSet(FAVORITES, emptySet())?.toSet() ?: emptySet()

    fun toggleFavorite(context: Context, uri: String): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val values = prefs.getStringSet(FAVORITES, emptySet())?.toMutableSet() ?: mutableSetOf()
        val added = if (values.add(uri)) true else {
            values.remove(uri)
            false
        }
        prefs.edit().putStringSet(FAVORITES, values).apply()
        return added
    }

    fun history(context: Context): List<String> =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(HISTORY, null)?.let { raw ->
                runCatching {
                    val array = JSONArray(raw)
                    buildList { for (i in 0 until array.length()) add(array.getString(i)) }
                }.getOrDefault(emptyList())
            } ?: emptyList()

    fun addHistory(context: Context, uri: String) {
        val values = history(context).toMutableList()
        values.remove(uri)
        values.add(0, uri)
        val array = JSONArray()
        values.take(100).forEach(array::put)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(HISTORY, array.toString()).apply()
    }
}
