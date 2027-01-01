package com.jarvis.assistant.ui.orb

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

data class SpherePoint(
    val x: Float,
    val y: Float,
    val z: Float,
    val radialOffset: Float
)

data class ProjectedPoint(
    val screenX: Float,
    val screenY: Float,
    val depth: Float, // -1f (far) .. +1f (near)
    val scale: Float
)

class FibonacciSphere(val pointCount: Int = 700) {
    val points: Array<SpherePoint>

    init {
        val goldenAngle = PI * (3.0 - sqrt(5.0))
        points = Array(pointCount) { i ->
            val y = 1.0 - (i.toDouble() / (pointCount - 1).coerceAtLeast(1)) * 2.0
            val radiusAtY = sqrt((1.0 - y * y).coerceAtLeast(0.0))
            val theta = goldenAngle * i
            val x = cos(theta) * radiusAtY
            val z = sin(theta) * radiusAtY
            // Deterministic per-dot phase seed for organic radial spread during listening
            val seed = sin(i * 12.9898 + 78.233) * 43758.5453
            val frac = (seed - kotlin.math.floor(seed)).toFloat()
            SpherePoint(
                x = x.toFloat(),
                y = y.toFloat(),
                z = z.toFloat(),
                radialOffset = 0.6f + frac * 0.8f
            )
        }
    }

    /**
     * Rotates a unit point around Y then X axes and projects into 2D using perspective.
     */
    fun project(
        point: SpherePoint,
        rotY: Float,
        rotX: Float,
        radiusPx: Float,
        centerX: Float,
        centerY: Float,
        radialSpread: Float
    ): ProjectedPoint {
        val cosY = cos(rotY)
        val sinY = sin(rotY)
        val cosX = cos(rotX)
        val sinX = sin(rotX)

        val scaleR = 1f + radialSpread * (point.radialOffset - 0.35f)
        val px = point.x * scaleR
        val py = point.y * scaleR
        val pz = point.z * scaleR

        // Rotate around Y axis
        val x1 = px * cosY + pz * sinY
        val z1 = -px * sinY + pz * cosY

        // Rotate around X axis
        val y2 = py * cosX - z1 * sinX
        val z2 = py * sinX + z1 * cosX

        val perspective = 2.8f / (2.8f - z2 * 0.6f)
        return ProjectedPoint(
            screenX = centerX + x1 * radiusPx * perspective,
            screenY = centerY + y2 * radiusPx * perspective,
            depth = z2.coerceIn(-1.2f, 1.2f),
            scale = perspective
        )
    }
}
