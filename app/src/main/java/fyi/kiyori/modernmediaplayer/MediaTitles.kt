package fyi.kiyori.modernmediaplayer

import android.content.Context
import android.media.MediaMetadataRetriever
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

/** Readable titles, artists and folder names for files that only have raw file names. */
object MediaTitles {
    data class Tags(val title: String, val artist: String, val album: String) {
        companion object {
            val Empty = Tags("", "", "")
        }
    }

    private val cache = LruCache<String, Tags>(4000)
    private val spaces = Regex("\\s+")
    private val brackets = Regex("[\\[(][^\\])]*(?:2160p|1080p|720p|480p|x264|x265|h\\.?264|h\\.?265|hevc|bluray|brrip|web-?dl|webrip|hdrip|dvdrip)[^\\])]*[\\])]", RegexOption.IGNORE_CASE)
    private val releaseTokens = Regex("\\b(?:2160p|1080p|720p|480p|x264|x265|h264|h265|hevc|bluray|brrip|webrip|web-dl|hdrip|dvdrip|aac|ac3)\\b", RegexOption.IGNORE_CASE)

    /** File name without extension, underscores and release-group noise. */
    fun cleanName(name: String, video: Boolean): String {
        val dot = name.lastIndexOf('.')
        var text = if (dot > 0 && name.length - dot - 1 in 1..4) name.substring(0, dot) else name
        if (video) text = text.replace(brackets, " ")
        text = text.replace('_', ' ')
        // "Movie.Name.2020.1080p" style names have dots instead of spaces.
        if (!text.contains(' ')) text = text.replace('.', ' ')
        if (video) text = text.replace(releaseTokens, " ")
        text = text.replace(spaces, " ").trim(' ', '-', '.', '_')
        return text.ifBlank { name }
    }

    /** Title from tags when known, otherwise the cleaned file name. */
    fun title(item: LocalMediaItem): String = item.title.ifBlank { cleanName(item.name, item.isVideo) }

    fun folderName(item: LocalMediaItem): String = item.folder.substringAfterLast('/')

    /** Tags already known without reading the file (from the media index or the cache). */
    fun known(item: LocalMediaItem): Tags? {
        if (item.title.isNotBlank() || item.artist.isNotBlank()) return Tags(item.title, item.artist, item.album)
        return cache.get(item.uri.toString())
    }

    /** Reads ID3 / container tags; blocking, call from a background thread. */
    fun readTags(context: Context, item: LocalMediaItem): Tags {
        known(item)?.let { return it }
        val retriever = MediaMetadataRetriever()
        val tags = try {
            retriever.setDataSource(context, item.uri)
            fun field(key: Int) = retriever.extractMetadata(key)?.trim().orEmpty()
            Tags(
                field(MediaMetadataRetriever.METADATA_KEY_TITLE),
                field(MediaMetadataRetriever.METADATA_KEY_ARTIST).ifBlank { field(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST) },
                field(MediaMetadataRetriever.METADATA_KEY_ALBUM)
            )
        } catch (_: Exception) {
            Tags.Empty
        } finally {
            runCatching { retriever.release() }
        }
        cache.put(item.uri.toString(), tags)
        return tags
    }

    /** Same item with tags filled in, for building the playback queue. */
    fun withTags(context: Context, item: LocalMediaItem): LocalMediaItem {
        if (!item.isAudio) return item
        val tags = readTags(context, item)
        return item.copy(title = tags.title, artist = tags.artist, album = tags.album)
    }

    /** Tags of an audio file, loaded in the background the first time a row becomes visible. */
    @Composable
    fun rememberTags(item: LocalMediaItem): Tags {
        val context = LocalContext.current
        val state = produceState(known(item) ?: Tags.Empty, item.uri) {
            if (item.isAudio && known(item) == null) {
                value = withContext(Dispatchers.IO) { readTags(context, item) }
            }
        }
        return state.value
    }

    /** "Artist · Album", or the folder name when the file has no tags. */
    fun subtitle(item: LocalMediaItem, tags: Tags): String {
        if (item.isAudio) {
            val parts = listOf(tags.artist, tags.album).filter { it.isNotBlank() }
            if (parts.isNotEmpty()) return parts.joinToString(" · ")
            return folderName(item).ifBlank { "Неизвестный исполнитель" }
        }
        return folderName(item)
    }

    fun plural(count: Int, one: String, few: String, many: String): String {
        val n = count % 100
        val text = when {
            n in 11..14 -> many
            count % 10 == 1 -> one
            count % 10 in 2..4 -> few
            else -> many
        }
        return String.format(Locale.US, "%d %s", count, text)
    }
}
