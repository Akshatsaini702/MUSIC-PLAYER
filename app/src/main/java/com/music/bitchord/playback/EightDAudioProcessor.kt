package com.music.bitchord.playback

import com.music.bitchord.playback.audio.AudioBlock
import com.music.bitchord.playback.audio.FloatAudioProcessor
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * "8D audio": the mix orbiting the listener's head rather than sitting in front
 * of it.
 *
 * The effect sold under that name is usually a slow auto-panner — the whole
 * track sliding left and right with nothing but a level difference between the
 * ears. That reads as a knob being turned, not as a source moving, because a
 * real source moving around a head changes three things at once:
 *
 *  1. **Level** (ILD). The near ear is louder. On its own this is all a plain
 *     panner does, and it is the least convincing of the three.
 *  2. **Arrival time** (ITD). Sound reaches the near ear up to about 0.65ms
 *     before the far one — the head is roughly 17cm across and sound covers
 *     that in that time. Below ~1.5kHz this is the cue the brain actually
 *     localises with, which is why a level-only pan feels like it is happening
 *     *in* the headphones rather than around them.
 *  3. **Timbre** (head shadow). The skull is in the way of the far ear, and it
 *     absorbs treble far more than bass, so the shadowed ear hears a duller
 *     copy. Behind the head the pinna stops helping and both ears dull
 *     slightly, which is what makes front and back distinguishable at all.
 *
 * All three are applied here, continuously, per sample — the orbit angle
 * advances every frame rather than every buffer, so there is no stepping to
 * hear on a slow rotation. The sines are computed per sample too: at two calls
 * a frame that is well under 1% of one core, and it is far easier to be sure
 * of than an interpolated control-rate version.
 *
 * ## What it does to the source
 *
 * Nothing is re-encoded, re-sampled or re-quantised: this runs inside the
 * Float32 stretch of [com.music.bitchord.playback.audio.DspChain], on the same
 * buffer every other stage uses, and it writes floats back without clamping, so
 * headroom survives to the sink exactly as it does with the effect off. With
 * [enabled] false it returns before reading a single sample, which is what
 * keeps a bit-exact path bit-exact — see the DspChain doc.
 *
 * It is still an effect, so switched *on* the sound changes: that is the point
 * of it. What it must not do is cost resolution, and it doesn't.
 *
 * ## Keeping the mix
 *
 * A literal orbit would collapse the record to mono first — one source cannot
 * be in two places — and a wide stereo mix is worth more than the swirl. So the
 * centre of the mix is what orbits, and the part of the record that was already
 * wide stays where the producer put it, scaled back by the depth. At depth 1
 * nearly everything travels; lower down, the stereo image survives with the
 * rotation over the top of it.
 */
class EightDAudioProcessor : FloatAudioProcessor {

    @Volatile
    var enabled: Boolean = false

    /**
     * Seconds for one full orbit. Clamped on read, so a value set from a
     * settings flow can never divide by zero here.
     */
    @Volatile
    var periodSeconds: Float = 12f

    /** How far out the orbit swings, 0..1 — see the class doc. */
    @Volatile
    var depth: Float = 0.8f

    private var sampleRate: Int = 0
    private var channelCount: Int = 0

    /** Where the source currently is, radians; 0 is straight ahead. */
    private var angle: Double = 0.0

    // Per-ear fractional delay lines, for the ITD. Sized once from the sample
    // rate and never reallocated while a stream plays.
    private var lineLeft = FloatArray(0)
    private var lineRight = FloatArray(0)
    private var writeIndex = 0

    /** One-pole head-shadow filter state, one per ear. */
    private var shadowLeft = 0f
    private var shadowRight = 0f

    override fun configure(sampleRate: Int, channelCount: Int) {
        this.sampleRate = sampleRate
        this.channelCount = channelCount
        if (channelCount != 2 || sampleRate <= 0) {
            releaseBuffers()
            return
        }
        // Enough room for the longest ITD at this rate, plus a frame of slack
        // so the interpolator's second tap is always inside the line.
        val needed = (sampleRate * MAX_ITD_SECONDS).toInt() + 4
        val size = Integer.highestOneBit(max(needed, 16) - 1) shl 1
        if (lineLeft.size != size) {
            lineLeft = FloatArray(size)
            lineRight = FloatArray(size)
        }
        flush()
    }

    override fun process(block: AudioBlock) {
        if (!enabled || block.frameCount == 0) return
        // Two ears is the whole premise; there is no near and far ear of a mono
        // voice note, and a 5.1 mix has its own idea of where things are.
        if (block.channelCount != 2) return
        val size = lineLeft.size
        if (size == 0 || sampleRate <= 0) return
        val mask = size - 1

        val d = depth.coerceIn(0f, 1f)
        if (d <= 0f) return
        val period = periodSeconds.coerceIn(MIN_PERIOD_SECONDS, MAX_PERIOD_SECONDS)
        val step = TWO_PI / (period.toDouble() * sampleRate)

        // How much of the original stereo width is left in place rather than
        // folded into the travelling centre.
        val keptWidth = 1f - 0.75f * d
        val maxDelaySamples = MAX_ITD_SECONDS * sampleRate * d

        val samples = block.samples
        val total = block.frameCount * 2
        var i = 0
        var theta = angle
        var w = writeIndex
        var shL = shadowLeft
        var shR = shadowRight

        while (i < total) {
            val left = samples[i]
            val right = samples[i + 1]

            // The travelling part and the part that stays.
            val mid = (left + right) * 0.5f
            val side = (left - right) * 0.5f * keptWidth

            // Write the orbiting signal into both lines; each ear reads it back
            // at its own delay below.
            lineLeft[w] = mid
            lineRight[w] = mid

            val sinT = sin(theta).toFloat()
            val cosT = cos(theta).toFloat()

            // ── 1. Arrival time ──────────────────────────────────────────────
            // sinT > 0 puts the source to the right, so the left ear is the far
            // one and waits; negative mirrors it. Only ever one ear is delayed,
            // which keeps the pair's *difference* right without adding latency
            // to the stream as a whole.
            val itd = sinT * maxDelaySamples
            val delayL = if (itd > 0f) itd else 0f
            val delayR = if (itd < 0f) -itd else 0f
            val ear = (1f + sinT * d) * QUARTER_PI
            var outL = readDelayed(lineLeft, w, mask, delayL)
            var outR = readDelayed(lineRight, w, mask, delayR)

            // ── 2. Level ─────────────────────────────────────────────────────
            // Constant-power pan, so the orbit does not pump as it crosses the
            // front: the two gains square-sum to one at every angle.
            outL *= cos(ear.toDouble()).toFloat()
            outR *= sin(ear.toDouble()).toFloat()

            // ── 3. Timbre ────────────────────────────────────────────────────
            // The shadowed ear is dulled, by an amount that follows how far
            // round the back of the head the source has gone. Behind the
            // listener both ears dull a little, which is the only honest cue
            // for front versus back on headphones.
            val behind = ((1f - cosT) * 0.5f) * d
            val shadowedL = max(0f, sinT) * d
            val shadowedR = max(0f, -sinT) * d
            val coeffL = shadowCoeff(shadowedL, behind)
            val coeffR = shadowCoeff(shadowedR, behind)
            shL += coeffL * (outL - shL)
            shR += coeffR * (outR - shR)
            // Mixed rather than replaced: a one-pole at full shadow is duller
            // than a real head, and leaving a little of the direct signal in
            // keeps the source present instead of sounding muffled.
            outL = shL * SHADOW_MIX + outL * (1f - SHADOW_MIX)
            outR = shR * SHADOW_MIX + outR * (1f - SHADOW_MIX)

            // The part of the mix that never moved, back where it was, and a
            // little makeup attenuation: the pan law peaks 3dB over centre at
            // the sides and this is a float buffer whose headroom the sink
            // still has to fit into an integer at the end.
            samples[i] = (outL + side) * OUTPUT_GAIN
            samples[i + 1] = (outR - side) * OUTPUT_GAIN

            w = (w + 1) and mask
            theta += step
            i += 2
        }

        // Wrapped rather than left to grow: a double accumulating a step this
        // small for an hour would start losing precision in the fraction that
        // matters.
        if (theta >= TWO_PI) theta -= TWO_PI * (theta / TWO_PI).toInt()
        angle = theta
        writeIndex = w
        shadowLeft = shL
        shadowRight = shR
    }

    /**
     * The line read [delay] samples back from the write head, interpolated
     * between the two neighbouring taps.
     *
     * The ITD is a fraction of a sample at these rates — about 29 samples at
     * 44.1kHz for the whole 0.65ms — so rounding it to whole samples would
     * quantise the orbit into audible steps as it crosses the front.
     */
    private fun readDelayed(line: FloatArray, writeAt: Int, mask: Int, delay: Float): Float {
        if (delay <= 0f) return line[writeAt]
        val whole = delay.toInt()
        val frac = delay - whole
        val a = line[(writeAt - whole) and mask]
        val b = line[(writeAt - whole - 1) and mask]
        return a + (b - a) * frac
    }

    /**
     * One-pole coefficient for an ear [shadowed] this much, with the source
     * [behind] the head by this much. Lower coefficient, duller ear.
     */
    private fun shadowCoeff(shadowed: Float, behind: Float): Float {
        val amount = (shadowed + behind * 0.45f).coerceIn(0f, 1f)
        return OPEN_COEFF + (SHUT_COEFF - OPEN_COEFF) * amount
    }

    override fun flush() {
        lineLeft.fill(0f)
        lineRight.fill(0f)
        writeIndex = 0
        shadowLeft = 0f
        shadowRight = 0f
    }

    override fun reset() {
        releaseBuffers()
        angle = 0.0
        channelCount = 0
        sampleRate = 0
    }

    private fun releaseBuffers() {
        lineLeft = FloatArray(0)
        lineRight = FloatArray(0)
        writeIndex = 0
        shadowLeft = 0f
        shadowRight = 0f
    }

    private companion object {
        const val TWO_PI = 2.0 * PI
        const val QUARTER_PI = (PI / 4.0).toFloat()

        /** Head about 17cm across at 343m/s: the far ear waits this long. */
        const val MAX_ITD_SECONDS = 0.00065f

        const val MIN_PERIOD_SECONDS = 4f
        const val MAX_PERIOD_SECONDS = 30f

        /** One-pole coefficient with the ear in the clear, and fully shadowed. */
        const val OPEN_COEFF = 1f
        const val SHUT_COEFF = 0.22f

        /** How much of the shadowed copy replaces the direct one at most. */
        const val SHADOW_MIX = 0.75f

        /** Makeup for the pan law's 3dB side peak. */
        const val OUTPUT_GAIN = 0.88f
    }
}
