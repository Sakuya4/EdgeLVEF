package com.example.test2

import kotlin.math.*
import org.junit.Test
import org.junit.Assert.*

class RecentMotionTest {
    private fun samples(start: Double) = (0..100).map { i ->
        val angle=(start+i*.002)/2
        val sign=if(i%3==0)-1.0 else 1.0
        XsensDotManager.ImuSample(i*20_000_000L,quatValid=true,quatNorm=1.0,
            quatW=sign*cos(angle),quatX=sign*sin(angle),quatY=0.0,quatZ=0.0,
            eulerValid=false,eulerX=null,eulerY=null,eulerZ=null,freeAccX=null,freeAccY=null,freeAccZ=null)
    }
    @Test fun usesOnlyRecentRotation() {
        val end=2_000_000_000L
        val data=samples(0.0)
        val features=RecentMotion.encode(data,end)!!
        for(i in features.indices) assertEquals(if(i%3==0)asinh(.05/.03).toFloat() else 0f,features[i],1e-5f)
        assertArrayEquals(features,RecentMotion.encode(samples(3.0),end),1e-5f)
        assertArrayEquals(features,RecentMotion.encode(data+data.last().copy(appTimestampNs=end+1,quatW=0.0),end),0f)
    }
    @Test fun incompleteOrOldUsesImageOnly() {
        val data=samples(0.0)
        val end=2_000_000_000L
        assertNull(RecentMotion.encode(emptyList(),end))
        assertNull(RecentMotion.encode(data.drop(1),end))
        assertNull(RecentMotion.encode(data,end+51_000_000L))
        assertNull(RecentMotion.encode(data.take(10)+data.drop(22),end))
        assertNull(RecentMotion.encode(data.dropLast(3)+data.last().copy(quatValid=false),end))
    }
}
