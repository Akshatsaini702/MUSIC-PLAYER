package com.music.bitchord.download

import android.content.Context
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.settings.AppSettings

/**
 * Saves what you actually listen to, when the auto-download switch is on.
 *
 * Driven from [com.music.bitchord.data.stats.ListeningRecorder] at the moment a
 * track starts counting as a play — past half its length — so a track skipped
 * after two seconds never reaches the disk. That threshold already exists for
 * the listening record; a second one here would only disagree with it.
 *
 * Everything else is [Downloads.enqueue]'s job: it already refuses duplicates
 * and enforces Wi-Fi only, and it is the one door into the queue, so this stays
 * a filter in front of it rather than a second download path.
 */
object AutoDownload {

    private lateinit var appContext: Context

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    fun onCounted(song: Song) {
        if (!this::appContext.isInitialized) return
        if (!AppSettings.autoDownload.value) return
        // Local files are already on the device.
        if (song.localUri != null || song.localPath != null) return
        if (song.videoId.isBlank()) return
        if (Downloads.saved.value.containsKey(song.videoId)) return
        runCatching { Downloads.enqueue(appContext, song) }
    }
}
