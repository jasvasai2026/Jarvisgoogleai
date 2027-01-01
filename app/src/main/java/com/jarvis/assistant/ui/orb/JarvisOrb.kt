package com.jarvis.assistant.ui.orb

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.jarvis.assistant.ui.theme.LocalJarvisPalette
import kotlin.math.sin

@Composable
fun JarvisOrb(
    state: OrbState,
    audioLevel: Float,
    pulseEnabled: Boolean = true,
    modifier: Modifier = Modifier
) {
    val palette = LocalJarvisPalette.current
    val dotBaseColor = palette.foreground
    val currentState by rememberUpdatedState(state)
    val currentAudio by rememberUpdatedState(audioLevel.coerceIn(0f, 1f))
    val currentPulse by rememberUpdatedState(pulseEnabled)

    val sphere = remember { FibonacciSphere(700) }
    val depthIndices = remember { IntArray(sphere.pointCount) { it } }
    val xs = remember { FloatArray(sphere.pointCount) }
    val ys = remember { FloatArray(sphere.pointCount) }
    val zs = remember { FloatArray(sphere.pointCount) }
    val scales = remember { FloatArray(sphere.pointCount) }

    var rotY by remember { mutableFloatStateOf(0f) }
    var rotX by remember { mutableFloatStateOf(0.22f) }
    var smoothedAudio by remember { mutableFloatStateOf(0f) }
    var smoothedAlpha by remember { mutableFloatStateOf(0.42f) }
    var smoothedDotScale by remember { mutableFloatStateOf(1f) }
    var smoothedRadiusMul by remember { mutableFloatStateOf(1f) }
    var smoothedSpread by remember { mutableFloatStateOf(0f) }
    var smoothedSpeedY by remember { mutableFloatStateOf(0.18f) }
    var breathPhase by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(Unit) {
        var lastNanos = 0L
        while (true) {
            withFrameNanos { frameNanos ->
                if (lastNanos == 0L) {
                    lastNanos = frameNanos
                    return@withFrameNanos
                }
                val dt = ((frameNanos - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
                lastNanos = frameNanos

                val targetSpeedY = when (currentState) {
                    OrbState.STANDBY -> 0.16f
                    OrbState.LISTENING -> 0.36f + currentAudio * 0.45f
                    OrbState.THINKING -> 1.65f
                    OrbState.SPEAKING -> 0.48f + currentAudio * 0.35f
                }
                val targetAlpha = when (currentState) {
                    OrbState.STANDBY -> 0.42f
                    OrbState.LISTENING -> 0.92f
                    OrbState.THINKING -> 0.85f
                    OrbState.SPEAKING -> 1.0f
                }
                val targetDotScale = when (currentState) {
                    OrbState.STANDBY -> 0.92f
                    OrbState.LISTENING -> 1.0f + currentAudio * 0.18f
                    OrbState.THINKING -> 0.72f
                    OrbState.SPEAKING -> 1.0f + (if (currentPulse) currentAudio * 0.55f else 0f)
                }
                val targetBreath = if (currentPulse) sin(breathPhase) else 0f
                val targetRadiusMul = when (currentState) {
                    OrbState.STANDBY -> 1f + targetBreath * 0.025f
                    OrbState.LISTENING -> 1f + targetBreath * 0.018f + (if (currentPulse) currentAudio * 0.07f else 0f)
                    OrbState.THINKING -> 0.97f + targetBreath * 0.02f
                    OrbState.SPEAKING -> 1f + (if (currentPulse) currentAudio * 0.18f else 0f)
                }
                val targetSpread = when (currentState) {
                    OrbState.LISTENING -> if (currentPulse) currentAudio * 0.28f else 0f
                    OrbState.SPEAKING -> if (currentPulse) currentAudio * 0.08f else 0f
                    else -> 0f
                }

                val damp = (dt * 8f).coerceIn(0f, 1f)
                val fastDamp = (dt * 14f).coerceIn(0f, 1f)

                smoothedAudio += (currentAudio - smoothedAudio) * fastDamp
                smoothedSpeedY += (targetSpeedY - smoothedSpeedY) * damp
                smoothedAlpha += (targetAlpha - smoothedAlpha) * damp
                smoothedDotScale += (targetDotScale - smoothedDotScale) * fastDamp
                smoothedRadiusMul += (targetRadiusMul - smoothedRadiusMul) * fastDamp
                smoothedSpread += (targetSpread - smoothedSpread) * fastDamp

                rotY += smoothedSpeedY * dt
                breathPhase += dt * if (currentState == OrbState.THINKING) 2.8f else 1.55f
                rotX = 0.22f + sin(breathPhase * 0.35f) * 0.08f
            }
        }
    }

    Canvas(
        modifier = modifier.semantics {
            contentDescription = "Jarvis orb, ${state.label}"
        }
    ) {
        val centerX = size.width * 0.5f
        val centerY = size.height * 0.5f
        val baseRadius = (minOf(size.width, size.height) * 0.36f) * smoothedRadiusMul
        val maxDotRadius = (minOf(size.width, size.height) * 0.0085f).coerceAtLeast(1.4f)

        val count = sphere.pointCount
        for (i in 0 until count) {
            val projected = sphere.project(
                point = sphere.points[i],
                rotY = rotY,
                rotX = rotX,
                radiusPx = baseRadius,
                centerX = centerX,
                centerY = centerY,
                radialSpread = smoothedSpread
            )
            xs[i] = projected.screenX
            ys[i] = projected.screenY
            zs[i] = projected.depth
            scales[i] = projected.scale
            depthIndices[i] = i
        }

        // Sort back-to-front without allocating (shell sort for 700 items is fast)
        var gap = count / 2
        while (gap > 0) {
            for (i in gap until count) {
                val temp = depthIndices[i]
                val tempZ = zs[temp]
                var j = i
                while (j >= gap && zs[depthIndices[j - gap]] > tempZ) {
                    depthIndices[j] = depthIndices[j - gap]
                    j -= gap
                }
                depthIndices[j] = temp
            }
            gap /= 2
        }

        // Draw back-to-front so nearer dots cleanly sit over farther dots
        for (i in 0 until count) {
            val p = depthIndices[i]
            val z = zs[p]
            val depth01 = ((z + 1f) * 0.5f).coerceIn(0f, 1f)
            val dotAlpha = (smoothedAlpha * (0.22f + 0.78f * depth01)).coerceIn(0f, 1f)
            val dotRadius = (maxDotRadius * (0.48f + 0.72f * depth01) * smoothedDotScale * (0.85f + scales[p] * 0.15f))
                .coerceAtLeast(0.8f)

            drawCircle(
                color = dotBaseColor.copy(alpha = dotAlpha),
                radius = dotRadius,
                center = Offset(xs[p], ys[p])
            )
        }
    }
}
