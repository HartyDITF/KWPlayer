package fyi.kiyori.modernmediaplayer.feature.library

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fyi.kiyori.modernmediaplayer.LocalMediaItem
import fyi.kiyori.modernmediaplayer.MediaArtwork
import fyi.kiyori.modernmediaplayer.MediaTitles
import fyi.kiyori.modernmediaplayer.feature.video.VideoTabColors
import java.util.Locale

private class SubFolder(val name: String, val path: String, val count: Int)

/**
 * VLC-style folder browser: folders first, then the files of the open folder, a breadcrumb on top
 * and "play / shuffle" for everything inside the current folder.
 */
@Composable
internal fun FolderBrowser(
    items: List<LocalMediaItem>,
    video: Boolean,
    colors: VideoTabColors,
    onPlay: (LocalMediaItem, List<LocalMediaItem>) -> Unit,
    onPlayAll: (List<LocalMediaItem>, Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    var path by rememberSaveable { mutableStateOf("") }
    BackHandler(enabled = path.isNotEmpty()) { path = path.substringBeforeLast('/', "") }

    // A folder that disappeared after a rescan must not leave the browser empty.
    val knownFolders = remember(items) { items.map { it.folder }.toSet() }
    if (path.isNotEmpty() && knownFolders.none { it == path || it.startsWith("$path/") }) path = ""

    val inside = remember(items, path) {
        if (path.isEmpty()) items else items.filter { it.folder == path || it.folder.startsWith("$path/") }
    }
    val files = remember(items, path) {
        items.filter { it.folder == path }.sortedBy { MediaTitles.title(it).lowercase(Locale.ROOT) }
    }
    val subFolders = remember(items, path) {
        val prefix = if (path.isEmpty()) "" else "$path/"
        val counts = LinkedHashMap<String, Int>()
        items.forEach { item ->
            if (item.folder.isNotEmpty() && item.folder.startsWith(prefix) && item.folder != path) {
                val name = item.folder.removePrefix(prefix).substringBefore('/')
                counts[name] = (counts[name] ?: 0) + 1
            }
        }
        counts.map { (name, count) -> SubFolder(name, prefix + name, count) }
            .sortedBy { it.name.lowercase(Locale.ROOT) }
    }

    Column(modifier.fillMaxSize()) {
        // breadcrumb
        val segments = if (path.isEmpty()) emptyList() else path.split('/')
        LazyRow(
            contentPadding = PaddingValues(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
        ) {
            item {
                Crumb("Все папки", path.isEmpty(), colors) { path = "" }
            }
            items(segments.size) { index ->
                val target = segments.take(index + 1).joinToString("/")
                Text("›", color = colors.muted, fontSize = 14.sp)
                Crumb(segments[index], index == segments.lastIndex, colors) { path = target }
            }
        }

        if (inside.isNotEmpty()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ActionPill("Воспроизвести", Icons.Rounded.PlayArrow, colors, filled = true) { onPlayAll(sortedForPlay(inside), false) }
                ActionPill("Перемешать", Icons.Rounded.Shuffle, colors, filled = false) { onPlayAll(sortedForPlay(inside), true) }
                Spacer(Modifier.weight(1f))
                Text(
                    countLabel(inside.size, video), color = colors.muted, fontSize = 12.sp,
                    modifier = Modifier.align(Alignment.CenterVertically)
                )
            }
        }

        if (subFolders.isEmpty() && files.isEmpty()) {
            Text("В этой папке нет файлов.", color = colors.muted, modifier = Modifier.padding(20.dp))
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            items(subFolders, key = { "d:" + it.path }) { folder ->
                Row(
                    Modifier.fillMaxWidth().clickable { path = folder.path }.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier.size(if (video) 96.dp else 56.dp, 56.dp).clip(RoundedCornerShape(10.dp)).background(colors.raised),
                        contentAlignment = Alignment.Center
                    ) { Icon(Icons.Rounded.Folder, null, tint = colors.accent, modifier = Modifier.size(30.dp)) }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(folder.name, color = colors.text, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(countLabel(folder.count, video), color = colors.muted, fontSize = 12.sp)
                    }
                }
            }
            items(files, key = { it.uri.toString() }) { item ->
                val tags = MediaTitles.rememberTags(item)
                val title = tags.title.ifBlank { MediaTitles.cleanName(item.name, item.isVideo) }
                Row(
                    Modifier.fillMaxWidth().clickable { onPlay(item, sortedForPlay(files)) }.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    MediaArtwork(
                        item = item,
                        modifier = Modifier.size(if (video) 96.dp else 56.dp, 56.dp),
                        accent = colors.accent, surface = colors.raised, corner = 8.dp
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(title, color = colors.text, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        val sub = if (item.isAudio) MediaTitles.subtitle(item, tags) else sizeText(item.size)
                        if (sub.isNotBlank()) Text(sub, color = colors.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

private fun sortedForPlay(list: List<LocalMediaItem>): List<LocalMediaItem> =
    list.sortedWith(compareBy({ it.folder.lowercase(Locale.ROOT) }, { MediaTitles.title(it).lowercase(Locale.ROOT) }))

private fun countLabel(count: Int, video: Boolean): String =
    if (video) MediaTitles.plural(count, "видео", "видео", "видео") else MediaTitles.plural(count, "трек", "трека", "треков")

private fun sizeText(size: Long): String = when {
    size >= 1_073_741_824L -> String.format(Locale.US, "%.1f ГБ", size / 1_073_741_824.0)
    size >= 1_048_576L -> String.format(Locale.US, "%.0f МБ", size / 1_048_576.0)
    size > 0L -> String.format(Locale.US, "%.0f КБ", size / 1024.0)
    else -> ""
}

@Composable
private fun Crumb(label: String, current: Boolean, colors: VideoTabColors, onClick: () -> Unit) {
    Text(
        label,
        color = if (current) colors.background else colors.text,
        fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1,
        modifier = Modifier.clip(RoundedCornerShape(8.dp))
            .background(if (current) colors.text else colors.raised)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp)
    )
}

@Composable
private fun ActionPill(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    colors: VideoTabColors,
    filled: Boolean,
    onClick: () -> Unit
) {
    Row(
        Modifier.height(36.dp).clip(RoundedCornerShape(18.dp))
            .background(if (filled) colors.accent else colors.raised)
            .clickable(onClick = onClick).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = if (filled) colors.background else colors.text, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, color = if (filled) colors.background else colors.text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}
