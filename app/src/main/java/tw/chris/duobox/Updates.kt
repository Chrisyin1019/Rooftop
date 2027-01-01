// SPDX-License-Identifier: GPL-3.0-only
package tw.chris.duobox

import android.app.Application
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import java.io.File

internal sealed interface UpdateState {
    data object Checking : UpdateState
    data class Found(val release: GitHubRelease) : UpdateState
    data class Downloading(val release: GitHubRelease, val bytes: Long) : UpdateState
    data class Ready(val release: GitHubRelease, val file: File) : UpdateState
    data class Failed(val message: String) : UpdateState
}

internal class Updates(private val app: Application, private val scope: CoroutineScope) {
    var state by mutableStateOf<UpdateState>(UpdateState.Checking)
        private set
    private var operation: Job? = null

    fun close() {
        operation?.cancel()
        operation = null
        val previous = state
        if (previous is UpdateState.Ready) previous.file.delete()
        state = UpdateState.Checking
    }

    private fun start(initial: UpdateState, action: suspend () -> UpdateState) {
        close()
        state = initial
        operation = scope.launch {
            try {
                state = action()
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                state = UpdateState.Failed(updateMessage(e))
            }
        }
    }

    fun check() = start(UpdateState.Checking) {
        UpdateState.Found(latestRelease())
    }

    fun download(release: GitHubRelease) {
        if (!release.newerThan(BuildConfig.VERSION_NAME)) return
        start(UpdateState.Downloading(release, 0L)) {
            val owner = currentCoroutineContext().job
            var last = -1L
            val file = downloadUpdate(app, release) { bytes ->
                val pct = bytes * 100 / release.size
                if (pct != last) {
                    last = pct
                    scope.launch {
                        if (operation === owner && owner.isActive && state is UpdateState.Downloading)
                            state = UpdateState.Downloading(release, bytes)
                    }
                }
            }
            UpdateState.Ready(release, file)
        }
    }
}
