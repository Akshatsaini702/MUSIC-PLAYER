package com.music.bitchord.ui.haptics

/**
 * The listener's answer to haptics, readable from anywhere that plays one.
 *
 * [Haptics] lives in `sharedUi` and the settings store lives in the app module
 * above it, so the setting cannot be read downwards. It is pushed here instead:
 * the app mirrors its preference flows into these two fields at startup and on
 * every change, and the motor reads them on the way to the vibrator.
 *
 * Volatile rather than synchronized: a tap that happens in the same instant as
 * a settings change may use either value, and both are correct answers.
 */
object HapticTuning {

    /**
     * The app's own switch, on top of the system's touch-feedback setting —
     * which [Haptics] honours separately and which this cannot override.
     */
    @Volatile
    var enabled: Boolean = true

    /**
     * How hard every pattern strikes, as a multiplier on its designed
     * amplitude. 1.0 is as written; [MIN]..[MAX] is the range the UI offers.
     *
     * Not a volume control on a buzzer — the patterns keep their shape and
     * their relative accents, so a three-beat skip still reads as a triplet at
     * either end of the range.
     */
    @Volatile
    var strength: Float = 1f

    const val MIN: Float = 0.3f
    const val MAX: Float = 1.6f

    /** [strength] clamped to the offered range, for the motor to scale by. */
    val effectiveStrength: Float
        get() = strength.coerceIn(MIN, MAX)
}
