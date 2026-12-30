package com.example.test2

import android.content.Context
import com.example.test2.application.*

class LocalModels(private val context:Context, private val imu:XsensDotManager):Models, AutoCloseable {
    private val b7 = lazy { CurrentAnalyzer(context) }
    private val m5 = lazy { M5gLvefAnalyzer(context) }
    override fun predict(windows:List<Window>):Cue {
        val seq = windows.map { CurrentAnalyzer.Obs(it.clip,it.at,FloatArray(14)) }
        val motion = if (imu.isConnected) RecentMotion.encode(imu.snapshotImuBuffer(),seq.last().at) else null
        val p = b7.value.predict(seq,motion) {}
        return Cue(p.label,p.confidence,p.margin,p.backend)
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
