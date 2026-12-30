package com.example.test2

import kotlin.math.abs
import kotlin.math.sqrt

// Relative orientation, independent of the mounting axis. Image change is not a distance.
class MotionFeedback {
    data class Reading(val degrees:Double?, val change:Double, val moving:Boolean)
    private var origin:DoubleArray? = null
    private var previous:DoubleArray? = null
    private var image:IntArray? = null
    private var lastMovement = -1000L
    private var consecutive = 0

    private fun angle(a:DoubleArray, b:DoubleArray):Double? =
        QuaternionKinematics.rotationVector(a,b)?.let { v ->
            Math.toDegrees(sqrt(v.sumOf { it*it }))
        }

    fun zero() { origin = null }
    fun update(ms:Long, pixels:IntArray, q:DoubleArray?):Reading {
        val before = image
        image = pixels
        val change = if (before==null) 0.0 else
            pixels.indices.sumOf { abs((pixels[it] and 255)-(before[it] and 255)) } / (255.0*pixels.size)
        if (q==null || origin==null) origin=q
        val degrees = q?.let { angle(origin!!,it) }
        val delta = if (q!=null && previous!=null) angle(previous!!,q) ?: 0.0 else 0.0
        previous=q
        // Require sustained change, then allow 450 ms to settle.
        consecutive=if (change>.085 || delta>.85) consecutive+1 else 0
        if (consecutive>=2 || delta>3.0) lastMovement=ms
        return Reading(degrees,change,ms-lastMovement<450)
    }
}
