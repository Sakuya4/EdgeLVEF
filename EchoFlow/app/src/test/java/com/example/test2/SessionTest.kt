package com.example.test2

import com.example.test2.application.*
import org.junit.Assert.*
import org.junit.Test

class SessionTest {
    private var label="HOLD"
    private val session=Session(object:Models {
        override fun predict(windows:List<Window>):Cue {
            assertEquals(4,windows.size)
            return Cue(label,.7,.2,"visual")
        }
        override fun estimate(samples:List<FloatArray>,times:LongArray):Float {
            assertEquals(32,M5gMath.sampleIndices(times).size)
            return 58f
        }
    })
    private val frame=ByteArray(65536)
    private fun feed(range:IntRange) {
        range.forEach { session.guide(frame,it*100000000L) }
    }
    @Test fun requiresRepeatedHoldAndClearsOnLoss() {
        assertFalse(session.start())
        feed(0..45)
        assertFalse(session.ready)
        feed(46..55)
        assertTrue(session.ready)
        label="LEFT"
        feed(56..65)
        assertFalse(session.start())
    }
    @Test fun rejectsWeakPredictions() {
        val gate=com.example.test2.domain.Guidance()
        gate.accept("HOLD",.8,.3)
        assertEquals("UNCERTAIN",gate.accept("HOLD",.8,.01))
        gate.accept("HOLD",.8,.3)
        assertFalse(gate.ready)
    }
    @Test fun cancelAndComplete() {
        feed(0..55)
        assertTrue(session.start())
        session.reset()
        assertFalse(session.recording)
        assertFalse(session.start())
        feed(60..115)
        assertTrue(session.start())
        assertFalse(session.start())
        repeat(55) { assertNull(session.record(floatArrayOf(),it*100000000L)) }
        assertEquals(58f,session.record(floatArrayOf(),5500000000L))
        assertFalse(session.ready)
        assertFalse(session.recording)
    }

    @Test fun pauseRequiresFreshFramesAndNewHoldVotes() {
        feed(0..55)
        assertTrue(session.ready)
        session.pauseMotion()
        assertFalse(session.start())
        feed(56..70)
        assertFalse(session.ready)
        feed(71..80)
        assertFalse(session.ready)
        feed(81..81)
        assertTrue(session.ready)
    }
    @Test fun noImuGuidanceSurvivesUncertainAndGap() {
        feed(0..55)
        session.pauseMotion()
        label="RIGHT"
        feed(110..154)
        assertFalse(session.ready)
        assertEquals("CHECKING",session.guide(frame,15500000000L)?.label)
        feed(156..164)
        assertEquals("RIGHT",session.guide(frame,16500000000L)?.label)
    }
}
