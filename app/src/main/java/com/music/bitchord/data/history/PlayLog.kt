package com.music.bitchord.data.history

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.FileProvider
import com.music.bitchord.data.model.Song
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Every play, one line each, kept forever and exportable.
 *
 * [com.music.bitchord.data.stats.ListeningStats] keeps monthly totals, which is
 * what Replay needs and is not a history: it can say a song was played forty
 * times in March but not when. This is the other half — an append-only log, one
 * JSON object per line, so a play costs one small write and a kill mid-write
 * loses at most the line being written.
 *
 * Ten years of listening is a few megabytes. Nothing is ever pruned.
 */
object PlayLog {

    private const val TAG = "PlayLog"
    private const val FILE_NAME = "play_log.jsonl"

    @Serializable
    data class Play(
        val at: Long,
        val videoId: String,
        val title: String,
        val artist: String,
        val album: String? = null,
        val playedMs: Long = 0L,
        val source: String = "stream",
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    private val json = Json { ignoreUnknownKeys = true }
    private lateinit var file: File

    fun init(context: Context) {
        file = File(context.filesDir, FILE_NAME)
    }

    /** Records one counted play. */
    fun append(song: Song, playedMs: Long) {
        if (!this::file.isInitialized) return
        val source = when {
            song.localUri != null || song.localPath != null -> "local"
            else -> "stream"
        }
        val line = json.encodeToString(
            Play.serializer(),
            Play(
                at = System.currentTimeMillis(),
                videoId = song.videoId,
                title = song.title,
                artist = song.artist,
                album = song.albumName,
                playedMs = playedMs,
                source = source,
            ),
        )
        scope.launch {
            lock.withLock {
                runCatching { file.appendText(line + "\n") }
                    .onFailure { Log.w(TAG, "could not append a play", it) }
            }
        }
    }

    suspend fun readAll(): List<Play> = withContext(Dispatchers.IO) {
        lock.withLock {
            if (!this@PlayLog::file.isInitialized || !file.isFile) return@withLock emptyList()
            file.readLines().mapNotNull { line ->
                line.takeIf { it.isNotBlank() }
                    ?.let { runCatching { json.decodeFromString(Play.serializer(), it) }.getOrNull() }
            }
        }
    }

    /**
     * Writes the whole history as CSV into the cache and opens the share sheet,
     * so it can go to Drive, WhatsApp or a laptop. Opens in Excel as-is.
     */
    suspend fun shareCsv(context: Context) {
        val plays = readAll()
        val out = withContext(Dispatchers.IO) {
            val dir = File(context.cacheDir, "shared").apply { mkdirs() }
            val target = File(dir, "listening-history.csv")
            val fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault())
            target.bufferedWriter().use { w ->
                w.write("played_at,title,artist,album,seconds_played,source,video_id\n")
                for (p in plays) {
                    w.write(
                        listOf(
                            fmt.format(Instant.ofEpochMilli(p.at)),
                            p.title,
                            p.artist,
                            p.album.orEmpty(),
                            (p.playedMs / 1000).toString(),
                            p.source,
                            p.videoId,
                        ).joinToString(",") { csv(it) },
                    )
                    w.write("\n")
                }
            }
            target
        }
        withContext(Dispatchers.Main) {
            val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", out)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/csv"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "Listening history")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(
                Intent.createChooser(send, "Export listening history")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    private fun csv(value: String): String =
        if (value.any { it == ',' || it == '"' || it == '\n' }) "\"" + value.replace("\"", "\"\"") + "\"" else value
}
