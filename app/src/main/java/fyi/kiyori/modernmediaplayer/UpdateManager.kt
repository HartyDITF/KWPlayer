package fyi.kiyori.modernmediaplayer

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File

/**
 * Single source of truth for app updates. The settings screen, the small "update" button and the
 * background [UpdateService] all read and write this state.
 */
object UpdateManager {
    data class State(
        val release: KwRelease? = null,
        val checking: Boolean = false,
        val downloading: Boolean = false,
        val progress: AppUpdater.DownloadProgress? = null,
        val apk: File? = null,
        val message: String = "Проверка обновлений доступна вручную."
    )

    private val mutableState = MutableStateFlow(State())
    val state: StateFlow<State> = mutableState.asStateFlow()

    /** The startup check runs once per process. */
    @Volatile
    var checkedThisProcess = false

    internal var handle: AppUpdater.DownloadHandle? = null

    internal fun update(block: (State) -> State) = mutableState.update(block)

    /** Checks GitHub for a newer release; with [autoDownload] a background download starts at once. */
    fun check(context: Context, autoDownload: Boolean) {
        val current = mutableState.value
        if (current.checking || current.downloading) return
        mutableState.update { it.copy(checking = true, message = "Проверяем…") }
        val appContext = context.applicationContext
        AppUpdater.check { release, error ->
            mutableState.update { s ->
                val same = release != null && release.versionName == s.release?.versionName
                s.copy(
                    checking = false,
                    release = release,
                    apk = if (same) s.apk else null,
                    progress = if (same) s.progress else null,
                    message = when {
                        error != null -> "Ошибка: $error"
                        release != null -> "Доступно обновление."
                        else -> "Установлена последняя версия."
                    }
                )
            }
            val now = mutableState.value
            if (release != null && autoDownload && now.apk == null && !now.downloading) startDownload(appContext)
        }
    }

    /** Starts (or resumes) the download in a foreground service, so it shows in the notification shade. */
    fun startDownload(context: Context) {
        val appContext = context.applicationContext
        runCatching {
            ContextCompat.startForegroundService(appContext, Intent(appContext, UpdateService::class.java))
        }.onFailure {
            mutableState.update { s -> s.copy(message = "Не удалось начать загрузку в фоне") }
        }
    }

    fun pause() {
        handle?.cancel()
    }
}
