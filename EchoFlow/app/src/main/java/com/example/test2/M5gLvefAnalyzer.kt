package com.example.test2

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import org.opencv.android.OpenCVLoader
import org.opencv.android.Utils
import org.opencv.core.Mat
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import org.tensorflow.lite.DataType
import org.tensorflow.lite.Interpreter
import org.tensorflow.lite.Tensor
import java.io.Closeable
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.security.MessageDigest

/** Released M5-G weights; no ED/ES selection, landmarks, or geometric EF fallback. */
class M5gLvefAnalyzer(context: Context) : Closeable {
    companion object {
        val HASHES=mapOf(
            "prefix" to "fed7abab3216789f6f2dafa5ff63eb08544d2505895110a88b8bf9fdfd4af204",
            "suffix" to "edd982cb650b30a016224dcc4aa84381e8245e7ada7918520a8582fbdb93cc64",
            "head" to "fc5d30b2a01f7fae328c523668dc60ca3eb3623772e6a9d39c16d62069b9115a")
        fun prepare(bitmap: Bitmap): FloatArray {
            check(OpenCVLoader.initDebug()) { "OpenCV 載入失敗" }
            val rgba=Mat(); val gray=Mat(); val small=Mat()
            try {
                Utils.bitmapToMat(bitmap,rgba)
                Imgproc.cvtColor(rgba,gray,Imgproc.COLOR_RGBA2GRAY)
                Imgproc.resize(gray,small,Size(112.0,112.0),0.0,0.0,Imgproc.INTER_AREA)
                val pixels=ByteArray(112*112); small.get(0,0,pixels)
                return FloatArray(pixels.size) { (pixels[it].toInt() and 255)/255f }
            } finally { rgba.release(); gray.release(); small.release() }
        }
    }
    private class Part(context: Context, name: String) : Closeable {
        private val model: ByteBuffer
        val runtime: Interpreter
        init {
            val bytes=context.assets.open("m5g/$name.tflite").use { it.readBytes() }
            val hash=MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
            check(hash==HASHES[name]) { "M5-G $name 權重雜湊不符" }
            model=ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder()).apply { put(bytes); rewind() }
            runtime=Interpreter(model,Interpreter.Options().setNumThreads(2).setUseXNNPACK(false))
            runtime.allocateTensors()
        }
        fun run(values: FloatArray): Map<String,FloatArray> {
            val input=runtime.getInputTensor(0)
            require(values.size==input.numElements())
            val buffer=ByteBuffer.allocateDirect(input.numBytes()).order(ByteOrder.nativeOrder())
            val quant=input.quantizationParams()
            for(value in values) {
                require(value.isFinite())
                when(input.dataType()) {
                    DataType.FLOAT32 -> buffer.putFloat(value)
                    DataType.INT8, DataType.UINT8 -> {
                        check(quant.scale>0)
                        val low=if(input.dataType()==DataType.INT8) -128 else 0
                        val high=if(input.dataType()==DataType.INT8) 127 else 255
                        buffer.put(Math.rint((value/quant.scale+quant.zeroPoint.toFloat()).toDouble()).toInt().coerceIn(low,high).toByte())
                    }
                    else -> error("Unsupported input dtype")
                }
            }
            buffer.rewind()
            val key=runtime.signatureKeys.single()
            val names=runtime.getSignatureOutputs(key)
            val tensors=names.associateWith { runtime.getOutputTensorFromSignature(it,key) }
            val outputs=names.associateWith { ByteBuffer.allocateDirect(tensors.getValue(it).numBytes()).order(ByteOrder.nativeOrder()) }
            runtime.runSignature(mapOf("input" to buffer),outputs,key)
            return outputs.mapValues { (name,bytes) -> decode(bytes,tensors.getValue(name)) }
        }
        private fun decode(bytes: ByteBuffer,tensor: Tensor): FloatArray {
            bytes.rewind(); val q=tensor.quantizationParams()
            return FloatArray(tensor.numElements()) {
                when(tensor.dataType()) {
                    DataType.FLOAT32 -> bytes.float
                    DataType.INT8 -> (bytes.get().toInt()-q.zeroPoint)*q.scale
                    DataType.UINT8 -> ((bytes.get().toInt() and 255)-q.zeroPoint)*q.scale
                    else -> error("Unsupported output dtype")
                }
            }
        }
        override fun close() { runtime.close() }
    }
    // These CPU graphs encode the desktop int8 rounding operations explicitly.
    // Keep ONNX optimizations off to avoid device-dependent fused kernels.
    private class FeaturePart(context: Context, name: String) : Closeable {
        private val env = OrtEnvironment.getEnvironment()
        private val session: OrtSession
        init {
            val bytes = context.assets.open("m5g/$name.onnx").use { it.readBytes() }
            val digest = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
            check(digest == HASHES[name]) { "Invalid LVEF feature model" }
            session = OrtSession.SessionOptions().use { opts ->
                opts.setIntraOpNumThreads(2)
                opts.setInterOpNumThreads(1)
                opts.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.NO_OPT)
                env.createSession(bytes, opts)
            }
        }
        fun run(values: FloatArray): Map<String,FloatArray> {
            val shape = longArrayOf(values.size.toLong())
            OnnxTensor.createTensor(env, FloatBuffer.wrap(values), shape).use { input ->
                session.run(mapOf("input" to input)).use { result ->
                    val data = (result[0] as OnnxTensor).floatBuffer
                    val features = FloatArray(data.remaining())
                    data.get(features)
                    return mapOf("features" to features)
                }
            }
        }
        override fun close() = session.close()
    }
    private val prefix=FeaturePart(context,"prefix")
    private val suffix=FeaturePart(context,"suffix")
    private val head=Part(context,"head")

    fun runClip(clip: FloatArray): Map<String,Float> {
        require(clip.size==32*112*112 && clip.all { it.isFinite() && it in 0f..1f })
        val before=FloatArray(32*7*7*112)
        for(t in 0 until 32) {
            val feature=prefix.run(clip.copyOfRange(t*112*112,(t+1)*112*112)).getValue("features")
            check(feature.size==7*7*112); feature.copyInto(before,t*feature.size)
        }
        val shifted=M5gMath.temporalShift(before,49,112)
        val features=FloatArray(32*960)
        for(t in 0 until 32) {
            val feature=suffix.run(shifted.copyOfRange(t*49*112,(t+1)*49*112)).getValue("features")
            check(feature.size==960); feature.copyInto(features,t*960)
        }
        val result=head.run(features).mapValues { it.value.single() }
        check(result.getValue("lvef").isFinite() && result.getValue("lvef") in 0f..100f) { "M5-G 輸出無效" }
        check(result.getValue("low_ef_logit").isFinite())
        return result
    }

    fun analyzeRecording(framesDir: File, timesNs: LongArray): Map<String,Float> {
        val indices=M5gMath.sampleIndices(timesNs)
        val clip=FloatArray(32*112*112)
        for((t,index) in indices.withIndex()) {
            val file=File(framesDir,"frame_%06d.png".format(java.util.Locale.US,index))
            val bitmap=BitmapFactory.decodeFile(file.absolutePath) ?: error("錄影影格遺失：${file.name}")
            try { prepare(bitmap).copyInto(clip,t*112*112) } finally { bitmap.recycle() }
        }
        return runClip(clip)
    }
    override fun close() { head.close(); suffix.close(); prefix.close() }
}
