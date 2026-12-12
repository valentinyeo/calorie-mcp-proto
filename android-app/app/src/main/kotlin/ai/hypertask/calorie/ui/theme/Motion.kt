@file:Suppress("ktlint:standard:property-naming")

package ai.hypertask.calorie.ui.theme

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer

/**
 * Every duration and curve on screen. No composable writes its own duration or easing.
 * Emil Kowalski's rules: decisive ease-out, no bounce, short, and never scale from zero.
 */
object Motion {
    /** Decisive out, no bounce: day switch, press, entrance. */
    val Enter = CubicBezierEasing(0.23f, 1f, 0.32f, 1f)

    /** The sheet drawer and larger surfaces. */
    val Exit = CubicBezierEasing(0.32f, 0.72f, 0f, 1f)

    /** Day switch, colour and alpha. */
    const val Fast = 150

    /** Card and sheet entrance. */
    const val Base = 200

    /** The hero and ledger cross-fade on a day switch. */
    const val Slow = 240

    /** Press feedback in and out. */
    const val PressIn = 160
    const val PressOut = 120

    /** The exact felt scale of a press, applied only to the pressed row or pill. */
    const val PressScale = 0.97f

    /** Entrances start here, never at zero: nothing on this screen appears from a point. */
    const val EntranceScale = 0.95f
}

/**
 * True when the system animator duration scale is 0. Read once per activity from
 * Settings.Global.ANIMATOR_DURATION_SCALE and provided here, never read inside a composable.
 */
val LocalReducedMotion = staticCompositionLocalOf { false }

/** A tween on the motion tokens that collapses to 0 ms under reduced motion. */
@Composable
fun <T> motionTween(durationMillis: Int, easing: Easing = Motion.Enter): TweenSpec<T> =
    tween(durationMillis = if (LocalReducedMotion.current) 0 else durationMillis, easing = easing)

/** Press feedback: scale to [Motion.PressScale] while pressed. Skipped under reduced motion. */
@Composable
fun Modifier.pressScale(interactionSource: InteractionSource): Modifier {
    val pressed by interactionSource.collectIsPressedAsState()
    val reduced = LocalReducedMotion.current
    val scale by animateFloatAsState(
        targetValue = if (pressed && !reduced) Motion.PressScale else 1f,
        animationSpec = tween(durationMillis = if (pressed) Motion.PressIn else Motion.PressOut, easing = Motion.Enter),
        label = "press",
    )
    return graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/** First-composition entrance: alpha and [Motion.EntranceScale] to full size over [Motion.Base]. */
@Composable
fun Modifier.entrance(): Modifier {
    val progress = remember { Animatable(0f) }
    val spec = motionTween<Float>(Motion.Base)
    LaunchedEffect(Unit) { progress.animateTo(1f, spec) }
    return graphicsLayer {
        val scale = Motion.EntranceScale + (1f - Motion.EntranceScale) * progress.value
        alpha = progress.value
        scaleX = scale
        scaleY = scale
    }
}
