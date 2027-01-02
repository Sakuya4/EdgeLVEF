package com.example.test2

import android.content.Context
import com.example.test2.application.*

class LocalModels(private val context:Context, private val imu:XsensDotManager):Models, AutoCloseable {
    private val b7 = lazy { CurrentAnalyzer(context) }
    private val m5 = lazy { M5gLvefAnalyzer(context) }
    @Volatile private var plaxRef: CurrentAnalyzer.Reference? = null

    fun lockPlaxReference() {
        if (!imu.isConnected) return
        val buf = imu.snapshotImuBuffer()
        if (buf.size >= 30) {
            plaxRef = CurrentAnalyzer.reference(buf.takeLast(90))
        }
    }

    fun clearPlaxReference() {
        plaxRef = null
    }

    override fun predict(windows:List<Window>):Cue {
        val buf = if (imu.isConnected) imu.snapshotImuBuffer() else emptyList()
        val ref = plaxRef?.takeIf { imu.isConnected && !it.broken }
        val seq = windows.mapIndexed { idx, it ->
            val dt = if (idx > 0) ((it.at - windows[idx - 1].at) / 1e9).coerceIn(0.0, 5.0) else 0.0
            val m = if (ref != null) CurrentAnalyzer.imu(ref, buf, it.at, dt) else FloatArray(14)
            CurrentAnalyzer.Obs(it.clip, it.at, m, ref)
        }
        val useRef = seq.any { it.m[13] == 1f }
        if (!useRef && ref != null && ref.broken) plaxRef = null
        val motion = if (!useRef && imu.isConnected) RecentMotion.encode(buf, seq.last().at) else null
        val p = b7.value.predict(seq, motion) {}
        return Cue(p.label, p.confidence, p.margin, p.backend, p.angleDeg, p.visProg, p.plaxQuality)
    }
    override fun estimate(samples:List<FloatArray>, times:LongArray):Float {
        val clip = FloatArray(32*112*112)
        M5gMath.sampleIndices(times).forEachIndexed { t,i -> samples[i].copyInto(clip,t*112*112) }
        return m5.value.runClip(clip).getValue("lvef")
    }
    override fun close() {
        if (b7.isInitialized()) b7.value.close()
        if (m5.isInitialized()) m5.value.close()
    }
}
