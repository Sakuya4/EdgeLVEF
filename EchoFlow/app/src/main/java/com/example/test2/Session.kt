package com.example.test2.application

import com.example.test2.domain.Guidance

data class Cue(
    val label:String,
    val confidence:Double,
    val margin:Double,
    val source:String,
    val targetDeg:Double? = null,
    val visProg:Double? = null,
    val quality:Double? = null
)
data class Window(val clip:ByteArray, val at:Long)

interface Models {
    fun predict(windows:List<Window>):Cue
    fun estimate(samples:List<FloatArray>, times:LongArray):Float
}

// Called serially by the scan worker. Only one measurement per confirmation.
class Session(private val models:Models) {
    private val gate = Guidance()
    private val frames = ArrayDeque<ByteArray>()
    private val windows = ArrayDeque<Window>()
    private val samples = mutableListOf<FloatArray>()
    private val times = mutableListOf<Long>()
    var recording = false
        private set
    val ready get() = gate.ready

    fun start():Boolean {
        if (!ready || recording) return false
        reset()
        recording = true
        return true
    }

    fun pauseMotion() {
        gate.pause()
        frames.clear()
        // Retain recent history only as context. Require 16 new frames after motion.
    }

    fun reset() {
        gate.reset()
        frames.clear()
        windows.clear()
        samples.clear()
        times.clear()
        recording = false
    }

    fun guide(gray:ByteArray, at:Long):Cue? {
        check(!recording)
        if (windows.isNotEmpty() && at-windows.last().at>3_000_000_000L) {
            windows.clear()
            gate.pause()
        }
        frames.addLast(gray)
        if (frames.size > 16) frames.removeFirst()
        if (frames.size < 16 || at - (windows.lastOrNull()?.at ?: -1000000000L) < 1000000000L) return null
        val clip = ByteArray(16*65536)
        frames.forEachIndexed { i,b -> b.copyInto(clip,i*65536) }
        windows.addLast(Window(clip,at))
        if (windows.size < 4) return null
        val cue = models.predict(windows.toList())
        windows.removeFirst()
        return cue.copy(label=gate.accept(cue.label,cue.confidence,cue.margin))
    }

    fun record(sample:FloatArray, at:Long, progress:(Long)->Unit = {}):Float? {
        check(recording)
        samples.add(sample)
        times.add(at)
        progress(((at-times.first())/1000000L).coerceIn(0L,5500L))
        if (at-times.first() < 5500000000L) return null
        return try { models.estimate(samples,times.toLongArray()) } finally { reset() }
    }
}
