/**
 * Convx Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.bitchord.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwitchColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.music.bitchord.ui.haptics.Haptic
import com.music.bitchord.ui.haptics.rememberHaptics
import kotlin.math.abs

private val TrackWidth = 51.dp
private val TrackHeight = 31.dp
private val ThumbSize = 26.dp
private val ThumbInset = 2.5.dp

/**
 * A switch with the bottom bar's selection slot for a thumb.
 *
 * Material's `Switch` is a solid knob sliding along a solid track, and it was
 * the one control in Settings that said nothing about the rest of the app. The
 * navigation bar's selected-tab slot does: it is a piece of glass that refracts
 * what is behind it, it overshoots its target and settles, and it stretches in
 * the direction it is travelling while it moves — see
 * [com.music.bitchord.ui.components.foldingtabbar.FoldingTabGroup], which this
 * borrows all three of from. Flipping a setting now reads as the same material
 * moving as changing tabs does.
 *
 * ## The stretch
 *
 * The squash is driven by the spring's own velocity rather than by a second
 * animation of its own, which is what keeps it honest: the thumb is widest
 * mid-flight, thins as the spring settles, and a flick back before it lands
 * stretches it the other way without any state to contradict. Exactly how the
 * nav slot does it, where the velocity comes off the drag.
 *
 * ## Drop-in
 *
 * The signature is Material's, [colors] included — accepted and ignored, since
 * every call site passes the same primary-tinted track and glass takes its
 * colour from what is behind it rather than from a parameter. That is what
 * allowed the switch to be replaced across all of Settings in one pass without
 * touching forty-odd call sites.
 */
@Composable
fun GlassSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    @Suppress("UNUSED_PARAMETER") colors: SwitchColors? = null,
) {
    val haptics = rememberHaptics()
    val accent = MaterialTheme.colorScheme.primary
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()

    // 0 is off, 1 is on. Held in an Animatable rather than animateFloatAsState
    // because the velocity is wanted, and only an Animatable reports it.
    val travel = remember { Animatable(if (checked) 1f else 0f) }
    LaunchedEffect(checked) {
        travel.animateTo(
            targetValue = if (checked) 1f else 0f,
            // Loose enough to overshoot and visibly settle, which is the whole
            // of the slot's character; any tighter and it reads as a fade.
            animationSpec = spring(
                dampingRatio = 0.55f,
                stiffness = Spring.StiffnessMediumLow,
            ),
        )
    }

    val pressScale by animateFloatAsState(
        targetValue = if (pressed && enabled) 1.1f else 1f,
        animationSpec = spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMedium),
        label = "glassSwitchPress",
    )
    val trackTint by animateColorAsState(
        targetValue = if (checked) accent else MaterialTheme.colorScheme.onSurfaceVariant,
        animationSpec = tween(220),
        label = "glassSwitchTrack",
    )
    val contentAlpha = if (enabled) 1f else 0.4f

    val travelDistance: Dp = TrackWidth - ThumbSize - ThumbInset * 2

    Box(
        modifier = modifier
            .size(width = TrackWidth, height = TrackHeight)
            .graphicsLayer { alpha = contentAlpha }
            .then(
                if (onCheckedChange != null) {
                    Modifier.toggleable(
                        value = checked,
                        enabled = enabled,
                        role = Role.Switch,
                        interactionSource = interaction,
                        indication = null,
                        onValueChange = { next ->
                            haptics.play(if (next) Haptic.ToggleOn else Haptic.ToggleOff)
                            onCheckedChange(next)
                        },
                    )
                } else {
                    Modifier
                }
            ),
        contentAlignment = Alignment.CenterStart,
    ) {
        // The track. Tinted towards the accent as it comes on, and always a
        // hairline rim so it has an edge of its own against a dark page — the
        // same reason [GLASS_EDGE_COLOR] exists.
        Box(
            Modifier
                .size(width = TrackWidth, height = TrackHeight)
                .clip(CircleShape)
                .background(trackTint.copy(alpha = if (checked) 0.9f else 0.22f))
                .border(GLASS_EDGE_WIDTH, GLASS_EDGE_COLOR, CircleShape),
        )

        Box(
            Modifier
                // Position and squash both in the draw phase: the spring runs
                // at frame rate, and reading its value in composition instead
                // would recompose the row sixty times a flip for no gain.
                .graphicsLayer {
                    translationX = ThumbInset.toPx() +
                        travelDistance.toPx() * travel.value.coerceIn(0f, 1f)
                    // Velocity is in units of travel per second; a spring this
                    // loose peaks around 6, so a sixth of it lands the stretch
                    // near a fifth of the thumb's width at full tilt. Clamped,
                    // because a repeated flick can spike it far past that.
                    val stretch = (abs(travel.velocity) / 6f).coerceIn(0f, 0.22f)
                    scaleX = (1f + stretch) * pressScale
                    scaleY = (1f - stretch * 0.55f) * pressScale
                }
                .size(ThumbSize)
                .shadow(elevation = 3.dp, shape = CircleShape, clip = false)
                .clip(CircleShape)
                .drawBehind { drawGlassThumb(checked, accent) },
        )
    }
}

/**
 * The thumb's glass, drawn rather than sampled.
 *
 * It cannot sample: every page is recorded into the app backdrop the real
 * glass reads from (see `layerBackdrop(appBackdrop)` in MainActivity), and a
 * surface *inside* that page sampling it asks the layer to draw itself while
 * it is still being recorded. That is what closed the app the moment Settings
 * opened. The bars get away with it because they sit outside the recording.
 *
 * So the material is painted: a clear body that is brighter at the top, a
 * specular highlight where light would catch a lens, a faint tint of the
 * accent through it when on, and a bright rim — what the nav slot looks like,
 * without reading a single pixel from behind it.
 */
private fun DrawScope.drawGlassThumb(checked: Boolean, accent: Color) {
    val r = size.minDimension / 2f
    val c = Offset(size.width / 2f, size.height / 2f)
    // Body.
    drawCircle(
        brush = Brush.verticalGradient(
            0f to Color.White.copy(alpha = 0.96f),
            1f to Color.White.copy(alpha = 0.80f),
        ),
        radius = r,
        center = c,
    )
    if (checked) drawCircle(accent.copy(alpha = 0.10f), radius = r, center = c)
    // Specular highlight, upper left, like light caught on a lens.
    drawCircle(
        brush = Brush.radialGradient(
            0f to Color.White.copy(alpha = 0.9f),
            1f to Color.White.copy(alpha = 0f),
            center = Offset(c.x - r * 0.35f, c.y - r * 0.4f),
            radius = r * 0.7f,
        ),
        radius = r,
        center = c,
    )
    // Lower inner shade, which is what gives it thickness.
    drawCircle(
        brush = Brush.verticalGradient(
            0.55f to Color.Transparent,
            1f to Color.Black.copy(alpha = 0.10f),
        ),
        radius = r,
        center = c,
    )
    // Rim.
    drawCircle(
        color = Color.White.copy(alpha = 0.7f),
        radius = r - 0.5.dp.toPx(),
        center = c,
        style = Stroke(width = 1.dp.toPx()),
    )
}
