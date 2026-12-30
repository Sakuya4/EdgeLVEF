package com.example.test2
import org.junit.Assert.*
import org.junit.Test

class M5gMathTest {
    @Test fun samplesFullRecordedIntervalAndUsesEarlierFrameOnTie() {
        val times=LongArray(111) { 1_000_000_000L+it*50_000_000L }
        val indices=M5gMath.sampleIndices(times)
        assertEquals(32,indices.size); assertEquals(0,indices.first()); assertEquals(110,indices.last())
        assertEquals(32,indices.toSet().size)
    }
    @Test(expected=IllegalArgumentException::class) fun rejectsShortRecording() {
        M5gMath.sampleIndices(LongArray(40) { it*50_000_000L })
    }
    @Test(expected=IllegalArgumentException::class) fun rejectsRecordingGap() {
        M5gMath.sampleIndices(LongArray(100) { it*50_000_000L+if(it>50) 1_000_000_000L else 0L })
    }
    @Test fun temporalShiftUsesAdjacentFrameWithZeroPaddedBoundaries() {
        val x=FloatArray(32*8) { it.toFloat()+1 }
        val y=M5gMath.temporalShift(x,1,8)
        assertEquals(x[8],y[0]); assertEquals(0f,y[1]); assertEquals(x[2],y[2])
        assertEquals(x[16],y[8]); assertEquals(x[1],y[9])
        assertEquals(0f,y[31*8]); assertEquals(x[30*8+1],y[31*8+1])
    }
}
