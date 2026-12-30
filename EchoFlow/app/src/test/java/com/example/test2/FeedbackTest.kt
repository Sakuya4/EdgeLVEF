package com.example.test2

import com.example.test2.domain.Guidance
import org.junit.Assert.*
import org.junit.Test

class FeedbackTest {
    @Test fun allReversalsNeedThreeConsistentVotes() {
        for ((a,b) in listOf("LEFT" to "RIGHT","HEADWARD" to "FOOTWARD","ROCK_LEFT" to "ROCK_RIGHT",
            "TILT_FORWARD" to "TILT_BACKWARD","ROTATE_CW" to "ROTATE_CCW")) {
            val g=Guidance()
            fun next(label:String)=g.accept(label,.8,.3)
            assertEquals("CHECKING",next(a))
            assertEquals(a,next(a))
            assertEquals("REVERSAL",next(b))
            assertEquals("CHECKING",next(a))
            g.pause()
            assertEquals("REVERSAL",next(b))
            assertEquals("REVERSAL",next(b))
            assertEquals(b,next(b))
            assertEquals("REVERSAL",next(a))
        }
    }
    @Test fun pauseCancelsReadyAndConfidenceVotes() {
        val g=Guidance()
        repeat(2){g.accept("HOLD",.9,.5)}
        assertTrue(g.ready)
        g.pause()
        assertFalse(g.ready)
        g.accept("HOLD",.9,.5)
        assertFalse(g.ready)
        assertEquals("UNCERTAIN",g.accept("LEFT",.2,.1))
    }
    @Test fun visionOnlySettlesAndResumes() {
        val f=MotionFeedback()
        fun tick(t:Long,v:Int)=f.update(t,intArrayOf(v),null)
        assertNull(tick(0,0).degrees)
        assertFalse(tick(100,60).moving)
        assertTrue(tick(200,0).moving)
        assertTrue(tick(640,0).moving)
        assertFalse(tick(650,0).moving)
    }
    @Test fun orientationUpdatesAndDisconnectClearsOrigin() {
        val f=MotionFeedback()
        fun tick(d:Double,t:Long):Double {
            val r=Math.toRadians(d/2)
            return f.update(t,intArrayOf(0),doubleArrayOf(Math.cos(r),0.0,0.0,Math.sin(r))).degrees!!
        }
        assertEquals(0.0,tick(10.0,0),.001)
        assertEquals(4.0,tick(14.0,100),.001)
        assertEquals(8.0,tick(18.0,200),.001)
        f.zero()
        assertEquals(0.0,tick(18.0,300),.001)
        assertNull(f.update(400,intArrayOf(0),null).degrees)
        assertEquals(0.0,tick(50.0,500),.001)
    }
}
