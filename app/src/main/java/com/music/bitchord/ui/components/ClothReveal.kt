/**
 * Convx Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.bitchord.ui.components

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import kotlin.math.PI
import kotlin.math.sin

/**
 * The search bar's opening: cloth pulled out of a hole rather than a box
 * getting wider.
 *
 * The bar already travels from the search button's circle to the full width of
 * the row — that part is layout, and [foldingtabbar.foldGeometry] owns it. What
 * this adds is what the fabric does on the way out, which is the difference
 * between a width animation and something being drawn out of somewhere:
 *
 *  - It **tapers**. Right at the hole the cloth is already at full height; the
 *    further from the hole, the less of it has come through yet. The leading
 *    edge is the narrowest part, and it fills out as the rest follows.
 *  - It **ripples**. One shallow wave runs along both edges, travelling away
 *    from the hole as the bar opens, the way a sheet shaken out does. It dies
 *    off as the cloth goes taut.
 *  - It **goes taut**. By the end every deviation is gone and the outline is
 *    exactly the capsule the bar rests at, so nothing is left bowed or soft
 *    against the glass rim drawn on top of it.
 *
 * Closing is the same path in reverse, because the shape is a pure function of
 * [progress] and holds no state of its own.
 *
 * @param progress 0 is shut, 1 is open and flat. Springs overshoot, so values
 *   slightly past 1 arrive here and are clamped to the resting capsule.
 * @param fromRight Which end the hole is at. The search button sits at the
 *   right of the row in a left-to-right layout, and the cloth comes out of it
 *   leftwards; a right-to-left layout mirrors both.
 */
internal fun clothRevealPath(
    size: Size,
    progress: Float,
    fromRight: Boolean,
): Path {
    val p = progress.coerceIn(0f, 1f)
    val radius = size.height / 2f
    val path = Path()
    if (size.width <= 0f || size.height <= 0f) return path
    // Both ends are the plain capsule of whatever bounds this has been given:
    // at rest that is the search button's own circle, and fully open it is the
    // bar. So the first and last frames are pixel-identical to no reveal at
    // all, and only the frames in between are cloth.
    if (p <= 0.004f || p >= 0.996f) {
        path.addRoundRect(RoundRect(0f, 0f, size.width, size.height, CornerRadius(radius)))
        return path
    }

    // How slack the sheet is: none at either end, most at the half-way point.
    // Flapping cloth that was still flapping at rest would just be a wobbly
    // search bar, and cloth that started deformed would not read as having
    // come out of anywhere.
    val slack = 4f * p * (1f - p)

    val centerY = size.height / 2f

    // Sampled rather than expressed in Béziers: the edge is a taper times a
    // sine, and fitting control points to that is harder to read and no
    // cheaper at this many segments.
    val steps = SEGMENTS
    val top = FloatArray(steps + 1)
    val bottom = FloatArray(steps + 1)
    val xs = FloatArray(steps + 1)

    for (i in 0..steps) {
        // 0 at the hole, 1 at the leading edge, whichever end that is.
        val d = i.toFloat() / steps
        val x = if (fromRight) size.width * (1f - d) else size.width * d
        xs[i] = x

        // The taper: full height at the hole, thinner towards the edge, and
        // the whole profile lifting towards full as the cloth comes through.
        val taper = 1f - slack * TAPER_DEPTH * d

        // One wave, travelling away from the hole. The phase runs with
        // progress so the crest moves outward rather than standing still.
        val wave = sin((d * WAVE_CYCLES - p * WAVE_TRAVEL) * TWO_PI).toFloat() *
            WAVE_AMPLITUDE * slack *
            // Pinned at the hole: the cloth is held there and cannot flap.
            d

        val half = (centerY * (taper + wave)).coerceIn(1f, centerY)
        top[i] = centerY - half
        bottom[i] = centerY + half
    }

    // Down the leading edge, back along the other side, closed at the hole.
    path.moveTo(xs[0], top[0])
    for (i in 1..steps) path.lineTo(xs[i], top[i])
    for (i in steps downTo 0) path.lineTo(xs[i], bottom[i])
    path.close()
    return path
}

/** Enough segments that the wave reads as a curve at a phone's pixel density. */
private const val SEGMENTS = 48
private const val TWO_PI = (2.0 * PI)

/** How much of its height the cloth loses at the leading edge, at full slack. */
private const val TAPER_DEPTH = 0.55f

/** Waves along the length, how far they travel, and how deep they are. */
private const val WAVE_CYCLES = 1.15f
private const val WAVE_TRAVEL = 0.75f
private const val WAVE_AMPLITUDE = 0.10f
