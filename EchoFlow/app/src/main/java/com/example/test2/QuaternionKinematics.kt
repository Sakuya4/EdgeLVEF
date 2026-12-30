package com.example.test2

import kotlin.math.atan2
import kotlin.math.sqrt

object QuaternionKinematics {
    fun angularVelocityRadPerSecond(
        previous: DoubleArray,
        current: DoubleArray,
        deltaSeconds: Double
    ): DoubleArray? {
        if (previous.size < 4 || current.size < 4 || deltaSeconds !in 0.001..0.2) {
            return null
        }

        val rotation = rotationVector(previous, current) ?: return null
        return DoubleArray(3) { rotation[it] / deltaSeconds }
    }

    fun rotationVector(previous: DoubleArray, current: DoubleArray): DoubleArray? {
        if (previous.size != 4 || current.size != 4) return null
        val q0 = normalize(previous) ?: return null
        var q1 = normalize(current) ?: return null
        if (dot(q0, q1) < 0.0) {
            q1 = q1.map { -it }.toDoubleArray()
        }

        val relative = multiply(conjugate(q0), q1)
        val vectorNorm = sqrt(
            relative[1] * relative[1] +
                relative[2] * relative[2] +
                relative[3] * relative[3]
        )
        if (vectorNorm < 1.0e-9) return doubleArrayOf(0.0, 0.0, 0.0)

        val angle = 2.0 * atan2(vectorNorm, relative[0].coerceIn(-1.0, 1.0))
        val scale = angle / vectorNorm
        return doubleArrayOf(
            relative[1] * scale,
            relative[2] * scale,
            relative[3] * scale
        )
    }

    private fun normalize(q: DoubleArray): DoubleArray? {
        if (q.take(4).any { !it.isFinite() }) return null
        val norm = sqrt(q.take(4).sumOf { it * it })
        if (norm < 1.0e-9) return null
        return DoubleArray(4) { q[it] / norm }
    }

    private fun conjugate(q: DoubleArray): DoubleArray =
        doubleArrayOf(q[0], -q[1], -q[2], -q[3])

    private fun multiply(a: DoubleArray, b: DoubleArray): DoubleArray = doubleArrayOf(
        a[0] * b[0] - a[1] * b[1] - a[2] * b[2] - a[3] * b[3],
        a[0] * b[1] + a[1] * b[0] + a[2] * b[3] - a[3] * b[2],
        a[0] * b[2] - a[1] * b[3] + a[2] * b[0] + a[3] * b[1],
        a[0] * b[3] + a[1] * b[2] - a[2] * b[1] + a[3] * b[0]
    )

    private fun dot(a: DoubleArray, b: DoubleArray): Double =
        a[0] * b[0] + a[1] * b[1] + a[2] * b[2] + a[3] * b[3]
}
