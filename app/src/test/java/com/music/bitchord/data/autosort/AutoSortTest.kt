package com.music.bitchord.data.autosort

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The automatic playlists' decision rules, as pure logic.
 *
 * [ArtistTagStore] itself cannot be built on the JVM — it needs a
 * [android.content.Context] for its assets and its files directory — so what is
 * pinned here is everything that does not: the script heuristic, the trust
 * ordering that keeps a correction from being undone, and the bucket mapping.
 *
 * The bug shapes these guard against, in order: a romanized Punjabi title read
 * as Hindi because Devanagari was checked first and Gurmukhi never; a remote
 * lookup quietly overwriting an answer the user typed; and a Punjabi rap track
 * appearing in exactly one of the two playlists it belongs to.
 */
class AutoSortTest {

    // ---- script detection -------------------------------------------------

    @Test
    fun `devanagari reads as hindi`() {
        assertEquals(Language.HINDI, ArtistTagStore.fromScript("कल हो ना हो"))
    }

    @Test
    fun `gurmukhi reads as punjabi`() {
        assertEquals(Language.PUNJABI, ArtistTagStore.fromScript("ਸੋਹਣੀ ਕੁੜੀ"))
    }

    @Test
    fun `gurmukhi wins a mixed title rather than losing to devanagari`() {
        // Punjabi releases are routinely titled with a Hindi word or two, and
        // checking Devanagari first would file every one of them as Hindi.
        assertEquals(Language.PUNJABI, ArtistTagStore.fromScript("ਪਿਆਰ का ਰੰਗ"))
    }

    @Test
    fun `a romanized title tells us nothing`() {
        // The common case, and the reason the chain cannot lean on script.
        assertNull(ArtistTagStore.fromScript("295"))
        assertNull(ArtistTagStore.fromScript("Brown Munde"))
    }

    // ---- trust ordering ---------------------------------------------------

    @Test
    fun `a remote lookup never overwrites what the user said`() {
        val mine = ArtistTag("khasa aala chahar", Language.HARYANVI, true, TagSource.USER)
        val lookup = ArtistTag("khasa aala chahar", Language.HINDI, true, TagSource.REMOTE)
        assertFalse(mine.supersededBy(lookup))
    }

    @Test
    fun `the user overrides the bundled list`() {
        val seeded = ArtistTag("raju punjabi", Language.PUNJABI, false, TagSource.SEED)
        val mine = ArtistTag("raju punjabi", Language.HARYANVI, false, TagSource.USER)
        assertTrue(seeded.supersededBy(mine))
    }

    @Test
    fun `anything at all beats an unresolved artist`() {
        val blank = ArtistTag("someone new", source = TagSource.UNKNOWN)
        assertTrue(blank.supersededBy(blank.copy(source = TagSource.SCRIPT)))
    }

    @Test
    fun `a second lookup may refine the first`() {
        // Equal trust supersedes, so re-running the chain can correct itself;
        // only a stronger source is protected.
        val first = ArtistTag("divine", Language.HINDI, false, TagSource.REMOTE)
        assertTrue(first.supersededBy(first.copy(isRap = true)))
    }

    // ---- buckets ----------------------------------------------------------

    @Test
    fun `every language has a bucket to land in`() {
        for (language in Language.entries) {
            val matches = AutoPlaylists.Bucket.entries.filter { it.language == language }
            assertEquals("one bucket for $language", 1, matches.size)
        }
    }

    @Test
    fun `rap sits beside the languages rather than among them`() {
        assertNull(AutoPlaylists.Bucket.RAP.language)
        assertEquals(AutoPlaylists.Bucket.RAP, AutoPlaylists.Bucket.displayOrder.last())
    }

    @Test
    fun `the playlists are shown in the order they were asked for`() {
        assertEquals(
            listOf(
                AutoPlaylists.Bucket.HINDI,
                AutoPlaylists.Bucket.ENGLISH,
                AutoPlaylists.Bucket.PUNJABI,
                AutoPlaylists.Bucket.HARYANVI,
                AutoPlaylists.Bucket.OTHER,
                AutoPlaylists.Bucket.RAP,
            ),
            AutoPlaylists.Bucket.displayOrder,
        )
    }

    // ---- keys -------------------------------------------------------------

    @Test
    fun `artist keys ignore case and surrounding space`() {
        assertEquals(ArtistTagStore.key("Karan Aujla"), ArtistTagStore.key("  karan aujla "))
    }
}
