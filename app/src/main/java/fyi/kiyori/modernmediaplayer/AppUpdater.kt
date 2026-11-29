package fyi.kiyori.modernmediaplayer

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

data class KwRelease(
    val versionName: String,
    val notes: String,
    val apkUrl: String,
    val apkSize: Long
)

object AppUpdater {
    private const val RELEASE_API =
        "https://api.github.com/repos/HartyDITF/KWPlayer/releases/latest"
    private val mainHandler = Handler(Looper.getMainLooper())

    fun check(onResult: (KwRelease?, String?) -> Unit) {
        Thread {
            var connection: HttpURLConnection? = null
            try {
                connection = (URL(RELEASE_API).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 10_000
                    readTimeout = 15_000
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("User-Agent", "KW-Player-Android")
                }
                if (connection.responseCode !in 200..299) {
                    error("GitHub вернул HTTP ${connection.responseCode}")
                }
                val json = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
                val version = json.optString("tag_name").removePrefix("v")
                val assets = json.optJSONArray("assets") ?: error("В релизе нет APK")
                var apkUrl: String? = null
                var apkSize = 0L
                for (index in 0 until assets.length()) {
                    val asset = assets.getJSONObject(index)
                    if (asset.optString("name") == "KWPlayer.apk") {
                        apkUrl = asset.optString("browser_download_url")
                        apkSize = asset.optLong("size")
                        break
                    }
                }
                val url = apkUrl ?: error("В последнем релизе не найден KWPlayer.apk")
                val release = KwRelease(
                    versionName = version,
                    notes = json.optString("body").ifBlank { "Описание изменений не добавлено." },
                    apkUrl = url,
                    apkSize = apkSize
                )
                mainHandler.post {
                    if (compareVersions(release.versionName, BuildConfig.VERSION_NAME) > 0) {
                        onResult(release, null)
                    } else {
                        onResult(null, null)
                    }
                }
            } catch (error: Exception) {
                mainHandler.post {
                    onResult(null, error.message ?: "Не удалось проверить обновления")
                }
            } finally {
                connection?.disconnect()
            }
        }.start()
    }

    /** Cancels a running [download]. The partial file is kept, so the next start resumes it. */
    class DownloadHandle {
        @Volatile
        internal var cancelled = false

        fun cancel() {
            cancelled = true
        }
    }

    data class DownloadProgress(val downloaded: Long, val total: Long, val bytesPerSecond: Long) {
        val fraction: Float get() = if (total > 0L) (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
    }

    /**
     * Downloads the APK with progress. An interrupted download (no network, cancel) leaves a
     * ".part" file and the next call continues from the same byte, not from zero.
     */
    fun download(
        context: android.content.Context,
        release: KwRelease,
        onProgress: (DownloadProgress) -> Unit,
        onResult: (File?, String?) -> Unit
    ): DownloadHandle {
        val handle = DownloadHandle()
        Thread {
            var connection: HttpURLConnection? = null
            try {
                val part = File(context.cacheDir, "KWPlayer-update.apk.part")
                val apk = File(context.cacheDir, "KWPlayer-update.apk")
                val expected = release.apkSize
                if (expected > 0L && part.length() > expected) part.delete()
                var offset = if (expected > 0L) part.length() else 0L
                if (expected <= 0L) part.delete()

                if (expected > 0L && offset == expected) {
                    apk.delete()
                    if (!part.renameTo(apk)) error("Не удалось сохранить APK")
                    mainHandler.post { onProgress(DownloadProgress(expected, expected, 0L)); onResult(apk, null) }
                    return@Thread
                }

                connection = (URL(release.apkUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 15_000
                    readTimeout = 30_000
                    setRequestProperty("User-Agent", "KW-Player-Android")
                    if (offset > 0L) setRequestProperty("Range", "bytes=$offset-")
                }
                val code = connection.responseCode
                if (code == 416) {
                    part.delete()
                    error("Загрузка сброшена, нажмите «Скачать» ещё раз")
                }
                if (code !in 200..299) error("Не удалось скачать APK: HTTP $code")
                val resumed = code == 206 && offset > 0L
                if (!resumed) offset = 0L
                val total = if (expected > 0L) expected else offset + connection.contentLengthLong.coerceAtLeast(0L)

                var downloaded = offset
                var lastEmit = 0L
                var windowStart = System.nanoTime()
                var windowBytes = 0L
                var speed = 0L
                java.io.FileOutputStream(part, resumed).use { output ->
                    connection.inputStream.use { input ->
                        val buffer = ByteArray(64 * 1024)
                        while (!handle.cancelled) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            windowBytes += read
                            val now = System.nanoTime()
                            if (now - lastEmit >= 200_000_000L) {
                                val elapsed = (now - windowStart) / 1_000_000_000.0
                                if (elapsed >= 0.5) {
                                    speed = (windowBytes / elapsed).toLong()
                                    windowStart = now
                                    windowBytes = 0L
                                }
                                lastEmit = now
                                val snapshot = DownloadProgress(downloaded, total, speed)
                                mainHandler.post { onProgress(snapshot) }
                            }
                        }
                    }
                }
                if (handle.cancelled) {
                    mainHandler.post { onResult(null, "Загрузка приостановлена") }
                    return@Thread
                }
                if (total > 0L && part.length() != total) error("Соединение прервано, загрузка продолжится с места остановки")
                if (part.length() == 0L) error("Скачанный APK пуст")
                apk.delete()
                if (!part.renameTo(apk)) error("Не удалось сохранить APK")
                val done = DownloadProgress(apk.length(), apk.length(), speed)
                mainHandler.post { onProgress(done); onResult(apk, null) }
            } catch (error: Exception) {
                mainHandler.post {
                    onResult(null, error.message ?: "Ошибка загрузки APK")
                }
            } finally {
                connection?.disconnect()
            }
        }.start()
        return handle
    }

    /** Intent that opens the Android installer, or the "unknown sources" screen if not allowed yet. */
    fun installIntent(context: android.content.Context, apk: File): Intent {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
            return Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val apkUri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apk)
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(apkUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun install(activity: Activity, apk: File): Boolean {
        val canInstall = Build.VERSION.SDK_INT < Build.VERSION_CODES.O || activity.packageManager.canRequestPackageInstalls()
        activity.startActivity(installIntent(activity, apk))
        return canInstall
    }

    private fun compareVersions(first: String, second: String): Int {
        val left = first.split(".", "-", "+").map { it.toIntOrNull() ?: 0 }
        val right = second.split(".", "-", "+").map { it.toIntOrNull() ?: 0 }
        for (index in 0 until maxOf(left.size, right.size)) {
            val difference = (left.getOrElse(index) { 0 }).compareTo(right.getOrElse(index) { 0 })
            if (difference != 0) return difference
        }
        return 0
    }
}
