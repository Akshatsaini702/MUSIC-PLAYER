package com.music.bitchord.data.autosort

import kotlinx.serialization.Serializable

/**
 * The language buckets the automatic playlists are built from.
 *
 * ## Why language and rap are not the same field
 *
 * The five playlists a user asks for — Hindi, English, Punjabi, Haryanvi and
 * Rap — look like one list of five options, and modelling them that way is the
 * mistake this file exists to avoid. The first four are languages; the fifth is
 * a genre. Punjabi rap is both, and on an Indian listener's library it is not a
 * rare edge case but a large share of the whole.
 *
 * Collapsed into a single enum, every Punjabi rap track forces a choice that is
 * wrong either way: filed under Punjabi it is missing from Rap, filed under Rap
 * it is missing from Punjabi, and the user reads either outcome as the feature
 * being broken. So [Language] answers "what language is this in" and nothing
 * else, and rap travels beside it as [ArtistTag.isRap].
 *
 * ## Why [OTHER] is not optional
 *
 * A library reaches past any four languages within a week — a Tamil track, a
 * film score, something instrumental, a song in Spanish. With no fallback those
 * tracks match no playlist at all and simply disappear from every view the
 * feature offers, which looks far more like a bug than a track in a bucket
 * nobody opens.
 */
enum class Language {
    HINDI,
    ENGLISH,
    PUNJABI,
    HARYANVI,

    /** Anything the four named buckets do not cover, including "not yet known". */
    OTHER,
    ;

    companion object {
        /** The order the playlists are shown in, which is the order asked for. */
        val displayOrder: List<Language> = listOf(HINDI, ENGLISH, PUNJABI, HARYANVI, OTHER)
    }
}

/**
 * Where a tag came from, which is what decides whether it may be overwritten.
 *
 * A tag is only ever replaced by one from a more trustworthy source, so a
 * remote lookup can never undo a correction the user made by hand, and a later
 * app update's seed list can never undo either. Without this ordering the
 * resolution chain quietly re-decides settled artists every time it runs.
 */
enum class TagSource(val trust: Int) {
    /** Nothing is known yet; the artist has been seen but not classified. */
    UNKNOWN(0),

    /** Inferred from the script the title is written in. Weakest real signal. */
    SCRIPT(1),

    /** Tags from Last.fm or MusicBrainz. */
    REMOTE(2),

    /** The list bundled with the app. */
    SEED(3),

    /** The user said so, by answering the prompt or correcting a playlist. */
    USER(4),
    ;
}

/**
 * One artist's classification, cached for the life of the install.
 *
 * ## Why the artist is the unit and not the song
 *
 * Classifying per song means deciding the same question once per track and
 * getting it wrong differently each time — the same artist lands in two
 * playlists depending on which of their songs was resolved by which step of the
 * chain. Classifying per artist means Sidhu Moosewala is decided once and every
 * track of his sorts itself, including the ones first heard months later.
 *
 * It costs accuracy in one case: an artist who genuinely works across two
 * languages. That is a real loss, and it is smaller than the alternative,
 * because the per-song signal available here (a romanized title and an artist
 * name) is almost never enough to tell those tracks apart anyway.
 *
 * @param artistKey the artist's name lowercased, matching how [ListeningStats]
 *   keys its own artist entries. A channel id would be a better identity, but
 *   the stats buckets are keyed by name and not every track carries an id.
 */
@Serializable
data class ArtistTag(
    val artistKey: String,
    val language: Language = Language.OTHER,
    val isRap: Boolean = false,
    val source: TagSource = TagSource.UNKNOWN,
) {
    /** True when [other] comes from a source at least as trustworthy as this one. */
    fun supersededBy(other: ArtistTag): Boolean = other.source.trust >= source.trust
}
