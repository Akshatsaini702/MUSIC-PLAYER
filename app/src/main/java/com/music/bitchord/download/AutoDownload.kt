package com.music.bitchord.download

import android.content.Context
import android.util.Log
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.settings.AppSettings
import java.util.concurrent.ConcurrentHashMap

/**
 * Saves what you actually listen to, when the auto-download switch is on.
 *
 * Driven from [com.music.bitchord.data.stats.ListeningRecorder] at the moment a
 * track starts counting as a play — past half its length — so a track skipped
 * after two seconds never reaches the disk.
 *
 * ## Why it holds a waiting list
 *
 * The first version handed every counted play straight to [Downloads.enqueue].
 * On mobile data with Wi-Fi-only on (the default), enqueue refuses and marks
 * the track failed, so nothing was ever saved and the Downloads page filled
 * with red rows. Now a track that can't be saved yet waits here, and the list
 * is retried on the next counted play and whenever the app comes forward —
 * by then you are often back on Wi-Fi.
 */
object AutoDownload {

    private const val TAG = "AutoDownload"

    private lateinit var appContext: Context
    private val waiting = ConcurrentHashMap<String, Song>()

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    /** How many counted plays are waiting for a connection that allows saving. */
    val waitingCount: Int get() = waiting.size

    fun onCounted(song: Song) {
        if (!this::appContext.isInitialized) return
        if (!AppSettings.autoDownload.value) return
        // Local files are already on the device.
        if (song.localUri != null || song.localPath != null) return
        if (song.videoId.isBlank()) return
        if (Downloads.saved.value.containsKey(song.videoId)) return
        waiting[song.videoId] = song
        retryWaiting()
    }

    /** Hands everything waiting to the download queue, if the connection allows it now. */
    fun retryWaiting() {
        if (!this::appContext.isInitialized) return
        if (!AppSettings.autoDownload.value) return
        if (waiting.isEmpty()) return
        if (!AppSettings.downloadsAllowedNow) return
        for ((id, song) in waiting.entries.toList()) {
            waiting.remove(id)
            if (Downloads.saved.value.containsKey(id)) continue
            runCatching { Downloads.enqueue(appContext, song) }
                .onFailure { Log.w(TAG, "could not queue $id", it) }
        }
    }
}
