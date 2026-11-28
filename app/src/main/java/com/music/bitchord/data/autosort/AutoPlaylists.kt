package com.music.bitchord.data.autosort

import com.music.bitchord.data.model.HomeShelf
import com.music.bitchord.data.model.Song
import com.music.bitchord.download.Downloads
import com.music.bitchord.data.model.ShelfItem
import com.music.bitchord.data.stats.ListeningStats
import com.music.bitchord.data.stats.TrackEntry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/**
 * The automatic playlists, derived on demand from what has been listened to.
 *
 * ## Why these are not stored playlists
 *
 * The obvious implementation adds a track to a real playlist as it plays. It is
 * also the one that cannot be corrected: a mistagged artist has by then written
 * rows into the wrong playlist, and fixing the tag does nothing about them. The
 * user corrects one artist and finds the same forty songs still in the wrong
 * place, which is worse than the original mistake because it looks like the
 * correction did not work.
 *
 * So nothing is stored. A playlist is a query over two things that are already
 * on disk — [ListeningStats]'s monthly buckets and [ArtistTagStore]'s table —
 * and retagging one artist moves every one of their tracks at once, in every
 * playlist, with no migration and no stale rows.
 *
 * The cost is that building the list reads every month's bucket, so this is a
 * [withContext] job and not something to call from a composable's body. Call it
 * when the library screen opens, and again when the tag table changes.
 *
 * ## Why a track can appear twice
 *
 * [Bucket.RAP] is a genre and the rest are languages, so a Punjabi rap track is
 * in both Punjabi and Rap by design — see [Language]. Deduplicating across
 * buckets would mean picking one, and there is no right pick.
 */
object AutoPlaylists {

    // ---- live shelves -----------------------------------------------------
    //
    // The first version rebuilt only when Home reloaded or a new artist was
    // tagged. A seeded artist is already tagged, so playing one changed
    // nothing, and the playlists sat empty until the app was killed. Now the
    // shelves rebuild themselves after every counted play, every tag change,
    // and once at start — and Home just collects them.

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val plays = MutableSharedFlow<Unit>(extraBufferCapacity = 8)
    private val _shelves = MutableStateFlow<List<HomeShelf>>(emptyList())

    /** The playlists as Home shelves, always current. */
    val shelves: StateFlow<List<HomeShelf>> = _shelves.asStateFlow()

    @Volatile private var started = false

    @OptIn(FlowPreview::class)
    fun start() {
        if (started) return
        started = true
        merge(
            plays,
            ArtistTagStore.tags.drop(1).map { },
        )
            .onStart { emit(Unit) }
            .debounce(1_500)
            .onEach { refreshNow() }
            .launchIn(scope)
    }

    /** Called by the recorder the moment a track counts as a play. */
    fun onPlayCounted() {
        plays.tryEmit(Unit)
    }

    private val _counts = MutableStateFlow<Map<Bucket, Int>>(emptyMap())

    /** How many songs each playlist holds right now — what Library's rows show. */
    val counts: StateFlow<Map<Bucket, Int>> = _counts.asStateFlow()

    suspend fun refreshNow() {
        // Give the stats writer a beat to take the sample that just counted.
        delay(300)
        val built = runCatching { build() }.getOrDefault(emptyMap())
        _counts.value = built.mapValues { it.value.size }
        _shelves.value = shelvesFrom(built)
    }

    // ---- Library ----------------------------------------------------------

    /**
     * The id a playlist opens under. The `local:` prefix is what keeps the
     * detail page from looking it up online or among downloaded releases.
     */
    const val BROWSE_PREFIX = "local:auto:"

    fun browseIdOf(bucket: Bucket): String = BROWSE_PREFIX + bucket.name

    fun bucketOf(browseId: String): Bucket? =
        browseId.takeIf { it.startsWith(BROWSE_PREFIX) }
            ?.removePrefix(BROWSE_PREFIX)
            ?.let { name -> Bucket.entries.firstOrNull { it.name == name } }

    /**
     * A playlist's songs, ready to play, most recently played first. A song
     * that is downloaded comes back as its downloaded copy, so the playlist
     * plays offline wherever it can.
     */
    suspend fun songsFor(bucket: Bucket): List<Song> {
        val rows = runCatching { build() }.getOrDefault(emptyMap())[bucket].orEmpty()
        val local = runCatching { Downloads.snapshotSongs().associateBy { it.videoId } }
            .getOrDefault(emptyMap())
        return rows.map { row ->
            local[row.videoId] ?: Song(
                videoId = row.videoId,
                title = row.title,
                artist = row.artist,
                thumbnailUrl = row.artworkUrl,
            )
        }
    }

    /** One automatic playlist. */
    enum class Bucket(val language: Language?) {
        HINDI(Language.HINDI),
        ENGLISH(Language.ENGLISH),
        PUNJABI(Language.PUNJABI),
        HARYANVI(Language.HARYANVI),

        /** Everything the four languages above do not cover. */
        OTHER(Language.OTHER),

        /** Cuts across the languages rather than sitting beside them. */
        RAP(null),
        ;

        companion object {
            /** Languages first, in the order asked for, then the genre. */
            val displayOrder: List<Bucket> =
                Language.displayOrder.mapNotNull { lang -> entries.firstOrNull { it.language == lang } } + RAP
        }
    }

    /**
     * A track as a playlist row: enough to show it and enough to play it.
     *
     * Not [com.music.bitchord.data.model.Song], because a stats bucket does not
     * hold everything a `Song` needs and inventing the missing fields here would
     * produce something that looks playable and is not. The caller resolves
     * [videoId] through the normal path.
     */
    data class Row(
        val videoId: String,
        val title: String,
        val artist: String,
        val artworkUrl: String?,
        val plays: Int,
        val lastPlayedAt: Long,
    )

    /**
     * Builds every bucket from the whole listening record.
     *
     * Rows are most recently played first, which is what a playlist generated
     * from listening is useful for; ranking by play count buries anything new.
     *
     * Tracks whose artist is not in the tag table land in [Bucket.OTHER] rather
     * than being dropped, and the artist is queued for resolution so the next
     * build places them properly.
     */
    suspend fun build(): Map<Bucket, List<Row>> = withContext(Dispatchers.IO) {
        val merged = LinkedHashMap<String, TrackEntry>()
        for (bucket in ListeningStats.exportAll()) {
            for (entry in bucket.tracks) {
                val existing = merged[entry.id]
                if (existing == null) merged[entry.id] = entry.copy() else existing.absorb(entry)
            }
        }

        val out = Bucket.entries.associateWith { mutableListOf<Row>() }

        for (entry in merged.values.sortedByDescending { it.last }) {
            val lead = ListeningStats.primaryArtist(entry.artist) ?: entry.artist
            val tag = ArtistTagStore.tagFor(lead)

            if (tag == null) {
                // Seen in the stats but never while the store was listening —
                // an install that predates this feature. Queue it; it will be
                // placed on the next build.
                ArtistTagStore.onArtistHeard(lead, entry.title)
            }

            val row = Row(
                videoId = entry.id,
                title = entry.title,
                artist = entry.artist,
                artworkUrl = entry.art,
                plays = entry.plays,
                lastPlayedAt = entry.last,
            )

            val language = tag?.language ?: Language.OTHER
            out[Bucket.entries.first { it.language == language }]?.add(row)
            if (tag?.isRap == true) out[Bucket.RAP]?.add(row)
        }

        out.mapValues { (_, rows) -> rows.toList() }
    }

    /** What each bucket is called on the Home screen. */
    fun Bucket.shelfTitle(): String = when (this) {
        Bucket.HINDI -> "Your Hindi"
        Bucket.ENGLISH -> "Your English"
        Bucket.PUNJABI -> "Your Punjabi"
        Bucket.HARYANVI -> "Your Haryanvi"
        Bucket.OTHER -> "Everything else you play"
        Bucket.RAP -> "Your Rap"
    }

    /**
     * The buckets as Home shelves, in the order asked for, empty ones left out.
     *
     * Each card is a track, written the way the rest of Home writes a track
     * ("Song • artist"), so a tap plays it through the same path every other
     * song card on the page takes — no new screen, no new player code.
     */
    suspend fun homeShelves(perShelf: Int = 30): List<HomeShelf> =
        shelvesFrom(runCatching { build() }.getOrDefault(emptyMap()), perShelf)

    private fun shelvesFrom(built: Map<Bucket, List<Row>>, perShelf: Int = 30): List<HomeShelf> {
        return Bucket.displayOrder.mapNotNull { bucket ->
            val rows = built[bucket].orEmpty()
            if (rows.isEmpty()) return@mapNotNull null
            HomeShelf(
                title = bucket.shelfTitle(),
                subtitle = "${rows.size} songs · sorted for you",
                items = rows.take(perShelf).map { row ->
                    ShelfItem(
                        title = row.title,
                        subtitle = "Song • ${row.artist}",
                        thumbnailUrl = row.artworkUrl,
                        videoId = row.videoId,
                        browseId = null,
                    )
                },
            )
        }
    }

    /**
     * Moves every track by [artistName] into [language], and in or out of
     * [Bucket.RAP].
     *
     * This is what a long-press correction calls. It writes one tag; the
     * playlists follow on the next [build].
     */
    fun correct(artistName: String, language: Language, isRap: Boolean) {
        ArtistTagStore.setByUser(artistName, language, isRap)
    }
}
