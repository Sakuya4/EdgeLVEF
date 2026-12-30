package com.example.test2

import kotlin.math.asinh

/** Four half-second body-frame rotations ending at the last image callback. */
internal object RecentMotion {
    fun encode(samples: List<XsensDotManager.ImuSample>, endNs: Long): FloatArray? {
        val start = endNs - 2_000_000_000L
        val usable = samples.filter { it.appTimestampNs in (start - 50_000_000L)..endNs &&
            it.quatValid && it.quatW != null && it.quatX != null && it.quatY != null && it.quatZ != null }
        var index = -1
        var previous: DoubleArray? = null
        val out = FloatArray(12)
        for (edge in 0..4) {
            val time = start + edge * 500_000_000L
            while (index + 1 < usable.size && usable[index+1].appTimestampNs <= time) {
                index++
                if (edge > 0 && usable[index].appTimestampNs - usable[index-1].appTimestampNs !in 0L..200_000_000L)
                    return null
            }
            if (index < 0) return null
            val s = usable[index]
            if (time - s.appTimestampNs !in 0L..50_000_000L) return null
            val q = doubleArrayOf(s.quatW!!, s.quatX!!, s.quatY!!, s.quatZ!!)
            if (previous != null) {
                val v = QuaternionKinematics.rotationVector(previous, q) ?: return null
                for (axis in 0..2) out[(edge-1)*3+axis] = asinh(v[axis]/0.03).toFloat()
            }
            previous = q
        }
        return out.takeIf { it.all(Float::isFinite) }
    }
}
