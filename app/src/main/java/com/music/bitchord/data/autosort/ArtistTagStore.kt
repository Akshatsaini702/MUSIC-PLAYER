package com.music.bitchord.data.autosort

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.util.Locale

/**
 * What language each artist works in, decided once and then remembered.
 *
 * ## The shape of the problem
 *
 * Every automatic playlist is a question about an artist, and the answer is
 * expensive to get and cheap to keep: a remote lookup costs a network round
 * trip, a prompt costs the user's attention, and both produce a fact that does
 * not change. So each artist is resolved at most once and the answer is written
 * to disk, keyed by the same lowercased name
 * [com.music.bitchord.data.stats.ListeningStats] uses for its own artist
 * entries.
 *
 * ## Why a file and not [android.content.SharedPreferences]
 *
 * The table grows with the library and has no natural ceiling — a few thousand
 * artists after a year of listening. Preferences rewrite their whole backing
 * file on every commit and are read into memory in one piece at startup, which
 * is the wrong shape for a table that only ever has one row added at a time.
 * [com.music.bitchord.data.stats.ListeningStats] already keeps its buckets as
 * JSON files in the app's own directory for the same reason; this follows it,
 * including the write-to-temporary-then-rename so a kill mid-write cannot leave
 * a half-written table behind.
 *
 * ## The resolution chain
 *
 * In order, stopping at the first step that produces an answer:
 *
 *  1. **The bundled seed list.** A few hundred artists mapped by hand, shipped
 *     in `assets/`. This is what makes the feature useful on first launch
 *     rather than after a month of corrections.
 *  2. **A remote lookup**, through [RemoteResolver]. Left as an interface
 *     because it is the only step that needs the network, and the only one
 *     worth faking in a test.
 *  3. **The script the title is written in.** Devanagari suggests Hindi,
 *     Gurmukhi suggests Punjabi. Weak, because most Indian releases on YouTube
 *     Music carry romanized titles, but free and occasionally decisive.
 *  4. **Nothing**, recorded as [TagSource.UNKNOWN] so the artist shows up in
 *     [unresolved] and the UI can ask about them later.
 *
 * Step 4 is deliberately not a guess. An artist filed as Hindi because nothing
 * better was available is indistinguishable, later, from one that was actually
 * resolved — and it is the wrong answers that get noticed, not the missing
 * ones.
 *
 * ## Haryanvi
 *
 * Step 2 will not find Haryanvi. Last.fm and MusicBrainz tag Haryanvi artists
 * as "Hindi", "Indian" or nothing at all, close to universally, and the names
 * actively mislead — Raju Punjabi is a Haryanvi artist. In practice that bucket
 * is built by the seed list and by [setByUser], and the chain's remote step
 * should be treated as unable to produce [Language.HARYANVI] at all.
 */
object ArtistTagStore {

    private const val FILE_NAME = "artist_tags.json"
    private const val SEED_ASSET = "artist_seed.json"
    private const val TAG = "ArtistTags"

    /** A source of tags that needs the network. Supplied by the app, faked in tests. */
    fun interface RemoteResolver {
        /**
         * @return a tag for [artistName], or `null` when the lookup found
         *   nothing usable. Must not throw; a failed lookup is a `null`.
         */
        suspend fun resolve(artistName: String): ArtistTag?
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writeLock = Mutex()
    private val json = Json { ignoreUnknownKeys = true }
    private val serializer = ListSerializer(ArtistTag.serializer())

    private lateinit var directory: File
    private var remote: RemoteResolver? = null
    private var seed: Map<String, ArtistTag> = emptyMap()

    private val _tags = MutableStateFlow<Map<String, ArtistTag>>(emptyMap())

    /** Every artist the store has an opinion about, keyed by [key]. */
    val tags: StateFlow<Map<String, ArtistTag>> = _tags.asStateFlow()

    /**
     * Artists seen but not classified, most recently seen first.
     *
     * This is what the "which playlist does this belong to?" prompt reads. It
     * is deliberately a list the UI pulls from rather than a notification the
     * store pushes: one question at a calm moment is useful, and a question per
     * unrecognised artist during a listening session is not.
     */
    val unresolved: List<String>
        get() = _tags.value.values
            .filter { it.source == TagSource.UNKNOWN }
            .map { it.artistKey }

    /** The key an artist name is stored under. Matches `ListeningStats`. */
    fun key(artistName: String): String = artistName.trim().lowercase(Locale.ROOT)

    fun init(context: Context, resolver: RemoteResolver? = null) {
        directory = context.filesDir
        remote = resolver
        seed = loadSeed(context)
        _tags.value = read()
    }

    /**
     * Notes that [artistName] was heard, and resolves it if it is new.
     *
     * Safe to call on every track change: an artist already in the table costs
     * a map lookup and nothing else.
     */
    fun onArtistHeard(artistName: String, trackTitle: String = "") {
        val k = key(artistName)
        if (k.isEmpty() || _tags.value.containsKey(k)) return
        scope.launch { resolveNow(artistName, trackTitle) }
    }

    /** The tag for [artistName], or `null` when the artist is not in the table. */
    fun tagFor(artistName: String): ArtistTag? = _tags.value[key(artistName)]

    /**
     * Records the user's own answer, which outranks every other source and is
     * never overwritten by a later lookup or app update.
     */
    fun setByUser(artistName: String, language: Language, isRap: Boolean) {
        val k = key(artistName)
        if (k.isEmpty()) return
        scope.launch { store(ArtistTag(k, language, isRap, TagSource.USER)) }
    }

    /** Forgets [artistName]'s tag, so the chain runs again next time it plays. */
    fun forget(artistName: String) {
        val k = key(artistName)
        scope.launch {
            writeLock.withLock {
                _tags.value = _tags.value - k
                persist(_tags.value)
            }
        }
    }

    /**
     * Runs the chain for one artist and stores whatever it produces.
     *
     * Exposed rather than private so a settings screen can offer "look up the
     * artists I have not classified" as an explicit, batched action.
     */
    suspend fun resolveNow(artistName: String, trackTitle: String = "") {
        val k = key(artistName)
        if (k.isEmpty()) return

        val existing = _tags.value[k]
        if (existing != null && existing.source != TagSource.UNKNOWN) return

        val resolved = seed[k]
            ?: runCatching { remote?.resolve(artistName) }
                .onFailure { Log.w(TAG, "remote lookup failed for $artistName", it) }
                .getOrNull()
                ?.copy(artistKey = k, source = TagSource.REMOTE)
            ?: fromScript(trackTitle)?.let { ArtistTag(k, it, false, TagSource.SCRIPT) }
            ?: ArtistTag(k, Language.OTHER, false, TagSource.UNKNOWN)

        store(resolved)
    }

    /**
     * Writes [tag] unless what is already stored came from a more trustworthy
     * source, and returns once it is on disk.
     *
     * Suspending rather than fire-and-forget so [resolveNow] genuinely means
     * "resolved": a batch that resolves a hundred artists and then reads
     * [tags] would otherwise race its own writes.
     */
    private suspend fun store(tag: ArtistTag) = writeLock.withLock {
        val current = _tags.value
        val existing = current[tag.artistKey]
        if (existing != null && !existing.supersededBy(tag)) return@withLock
        val next = current + (tag.artistKey to tag)
        _tags.value = next
        persist(next)
    }

    // ---- script detection -------------------------------------------------

    /**
     * The language the title's own script implies, or `null` for Latin text.
     *
     * Only Devanagari and Gurmukhi are read. Devanagari is shared by Hindi,
     * Marathi and Nepali among others, so this is a suggestion and is stored at
     * [TagSource.SCRIPT] trust accordingly.
     */
    internal fun fromScript(text: String): Language? {
        var devanagari = 0
        var gurmukhi = 0
        for (ch in text) {
            when (ch.code) {
                in 0x0900..0x097F -> devanagari++
                in 0x0A00..0x0A7F -> gurmukhi++
            }
        }
        return when {
            gurmukhi > devanagari && gurmukhi > 0 -> Language.PUNJABI
            devanagari > 0 -> Language.HINDI
            else -> null
        }
    }

    // ---- storage ----------------------------------------------------------

    private fun loadSeed(context: Context): Map<String, ArtistTag> = runCatching {
        context.assets.open(SEED_ASSET).bufferedReader().use { it.readText() }
            .let { json.decodeFromString(serializer, it) }
            .associate { key(it.artistKey) to it.copy(artistKey = key(it.artistKey), source = TagSource.SEED) }
    }.onFailure { Log.w(TAG, "no seed list bundled", it) }.getOrDefault(emptyMap())

    private fun read(): Map<String, ArtistTag> = runCatching {
        val file = File(directory, FILE_NAME)
        if (!file.isFile) return seed
        val stored = json.decodeFromString(serializer, file.readText())
            .associateBy { it.artistKey }
        // The seed fills gaps but never overrides what is on disk: a tag stored
        // here is either the user's or a lookup's, and both outrank the bundle.
        seed + stored
    }.onFailure { Log.w(TAG, "tag table unreadable, starting from the seed", it) }
        .getOrDefault(seed)

    private fun persist(value: Map<String, ArtistTag>) {
        runCatching {
            // Only what the seed does not already say, so the file stays small
            // and a later seed update is free to correct its own entries.
            val own = value.values.filter { it.source != TagSource.SEED }
            val temporary = File(directory, "$FILE_NAME.tmp")
            temporary.writeText(json.encodeToString(serializer, own))
            temporary.renameTo(File(directory, FILE_NAME))
        }.onFailure { Log.w(TAG, "could not write the tag table", it) }
    }
}
