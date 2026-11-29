package com.music.bitchord.ui.haptics

import androidx.compose.runtime.Composable

/**
 * What a touch *meant*, not what it should feel like — the shape of the buzz is
 * this file's business, so a screen never has to know what the motor under it
 * can do.
 *
 * Everything here is deliberately brief. The longest pattern is a three-beat
 * one under 65ms; a haptic that outlasts the finger stops reading as a response
 * to the tap and starts reading as the phone ringing.
 */
enum class Haptic {
    /**
     * The lightest single beat, for something that repeats while a finger is
     * still down — a drag crossing a tab boundary, say. Anything firmer becomes
     * a rattle once it fires ten times in a row.
     */
    Tick,

    /** A plain button press with no state behind it: More, Download, Menu. */
    Tap,

    /** A discrete choice landing: a tab, a filter pill, the end of a scrub. */
    Select,

    /** Switching something on — a light lead-in *rising* into a firm beat. */
    ToggleOn,

    /** Switching it back off — the same pair mirrored, so it falls away. */
    ToggleOff,

    /** Forward through the queue: an accelerating triplet. */
    SkipNext,

    /** Backward: [SkipNext] reversed, which is what makes the pair legible. */
    SkipPrevious,

    /** Playback starting — swells into the beat that lands. */
    Resume,

    /** Playback stopping — lands first, then releases. */
    Pause,

    /** Something growing to fill the screen, e.g. the mini player opening. */
    Expand,

    /**
     * A swipe completing and committing to something — a row swiped to queue,
     * a page thrown sideways. Firmer than [Select] and asymmetric, so it reads
     * as a throw that landed rather than a button that clicked.
     */
    Swipe,

    /**
     * A value crossing one notch of a continuous control: a scrubber passing
     * the next step, a volume bar crossing a decibel. The faintest beat in the
     * set, because it fires many times through one gesture — see [Tick], which
     * this is a lighter sibling of.
     */
    Notch,

    /**
     * A continuous control reaching an end stop — a scrubber at either end of
     * the track, the volume at full or silent. Reads as hitting something.
     */
    Edge,
}

/**
 * A handle on the device's motor, obtained with [rememberHaptics].
 *
 * The phone's is the vibrator; a desktop has nothing to buzz, and its handle
 * does nothing.
 */
expect class Haptics {
    fun play(haptic: Haptic)
}

/** `val haptics = rememberHaptics()`, then `haptics.play(Haptic.Select)`. */
@Composable
expect fun rememberHaptics(): Haptics
