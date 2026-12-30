package com.example.test2

/** Exact CPU operations around the released M5-G TFLite partitions. */
object M5gMath {
    fun sampleIndices(timesNs: LongArray): IntArray {
        require(timesNs.size >= 32) { "影格不足" }
        require(timesNs.zipWithNextList().all { it > 0 && it <= 750_000_000L }) { "影格時間不連續或間隔過大" }
        val duration=timesNs.last()-timesNs.first()
        require(duration >= 4_500_000_000L) { "影片不足 4.5 秒" }
        val relative=timesNs.map { it-timesNs.first() }
        val indices=IntArray(32) { i ->
            val target=duration.toDouble()*i/31.0
            relative.indices.minByOrNull { kotlin.math.abs(relative[it]-target) }!!
        }
        require(indices.toSet().size >= 24) { "有效取樣影格不足" }
        return indices
    }
    private fun LongArray.zipWithNextList() = (1 until size).map { this[it]-this[it-1] }

    fun temporalShift(features: FloatArray, spatial: Int, channels: Int): FloatArray {
        require(features.size == 32*spatial*channels && channels % 8 == 0)
        val output=FloatArray(features.size)
        val fold=channels/8
        for(t in 0 until 32) for(p in 0 until spatial) for(c in 0 until channels) {
            val source=when { c<fold -> t+1; c<2*fold -> t-1; else -> t }
            if(source in 0 until 32) output[(t*spatial+p)*channels+c]=features[(source*spatial+p)*channels+c]
        }
        return output
    }
}
