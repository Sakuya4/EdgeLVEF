package com.example.test2
import ai.onnxruntime.*
import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import android.util.Log
import java.io.File
import java.nio.*
import java.security.MessageDigest
import kotlin.math.*

class CurrentAnalyzer(private val ctx:Context) : AutoCloseable {
    private val env=OrtEnvironment.getEnvironment()
    private fun open(name:String,hash:String):OrtSession {
        val f=File(ctx.filesDir,hash+".onnx")
        val digest=MessageDigest.getInstance("SHA-256")
        if (!f.exists()) {
            val tmp=File(ctx.filesDir,hash+".tmp")
            ctx.assets.open(name).use { source -> tmp.outputStream().use { source.copyTo(it,262144) } }
            check(tmp.renameTo(f))
        }
        f.inputStream().use { source ->
            val b=ByteArray(262144)
            while(true){val n=source.read(b); if(n<0)break;digest.update(b,0,n)}
        }
        check(digest.digest().joinToString(""){"%02X".format(it)}==hash){"Model checksum failed"}
        return OrtSession.SessionOptions().use { opt ->
            opt.setIntraOpNumThreads(4)
            opt.setInterOpNumThreads(1)
            opt.setCPUArenaAllocator(false)
            env.createSession(f.absolutePath,opt)
        }
    }
    private val enc=open("echo.onnx","8C66A1654FA5B245E69356F2C4188835A66998902BCDBDFBC8252D33C3E71600")
    private val head=open("b7.onnx","EB0D581DF68A39BE6DEF3622FCC2B2F6388EF175FF6D731B71FBA77C6173AEA0")
    private val cal=open("calibration.onnx","13E953A6CD5CBF5D5E95EC1A4F16234CE2CE5F62779FF65595DCA4A2EBEA755F")
    private val recentHead=open("motion_fusion.onnx","0A88B3B4A1DC8792B332FB07223906E786C3AA29A39518D52309EDB7EB31835A")
    internal fun motionResidual(delta:FloatArray):FloatArray =
        runModel(recentHead,mapOf("delta" to tensor(delta,1,12)),12)
    class Reference(val q0:DoubleArray, val start:Long) {
        val evidence = DoubleArray(3)
        @Volatile var broken = false
        var continuous = q0
        var last = start
    }
    data class Obs(val clip:ByteArray,val at:Long,val m:FloatArray,val reference:Reference?=null)
    private fun runModel(session:OrtSession,feed:Map<String,OnnxTensor>,size:Int):FloatArray {
        val out=FloatArray(size)
        try { session.run(feed).use { (it[0] as OnnxTensor).floatBuffer.get(out) } }
        finally { feed.values.forEach { it.close() } }
        check(out.all { it.isFinite() })
        return out
    }
    private val labels=listOf("LEFT","RIGHT","HEADWARD","FOOTWARD","TILT_FORWARD","TILT_BACKWARD","ROCK_LEFT","ROCK_RIGHT","ROTATE_CW","ROTATE_CCW","MOVE_TOWARD","HOLD")
    private fun tensor(x:FloatArray,vararg shape:Long)=OnnxTensor.createTensor(env,FloatBuffer.wrap(x),shape)
    // Successive windows share three immutable clips. Reuse their encoder outputs only.
    private val features = LinkedHashMap<ByteArray,FloatArray>()
    @Synchronized fun predict(seq:List<Obs>,recent:FloatArray?=null,progress:(Int)->Unit):Prediction {
        require(seq.size==4 && seq.all{it.clip.size==16*65536 && it.m.size==14})
        val start=SystemClock.elapsedRealtime()
        val maps=FloatArray(4*768*256)
        val motion=FloatArray(56)
        val valid=FloatArray(4)
        val context=FloatArray(8)
        for((i,o) in seq.withIndex()){
            progress(i+1)
            val encoded=features.getOrPut(o.clip) {
                val buf=ByteBuffer.allocateDirect(o.clip.size).order(ByteOrder.nativeOrder())
                buf.put(o.clip);buf.rewind()
                val output=FloatArray(768*256)
                OnnxTensor.createTensor(env,buf,longArrayOf(1,16,256,256),OnnxJavaType.UINT8).use { x ->
                    enc.run(mapOf("gray" to x)).use { (it[0] as OnnxTensor).floatBuffer.get(output) }
                }
                output
            }
            encoded.copyInto(maps,i*encoded.size)
            if (features.size>4) features.remove(features.keys.first())
            if(o.m[13]==1f)o.m.copyInto(motion,i*14)
            valid[i]=o.m[13]
            if(i>0){
                context[i*2]=ln1p((o.at-seq[i-1].at)/1e9).toFloat()
                context[i*2+1]=1f
            }
        }
        fun imageInputs()=mutableMapOf("maps" to tensor(maps,4,768,16,16),"context" to tensor(context,1,4,2))
        // Prefix-only mounting evidence within this reference. No future observations.
        val ref=seq.last().reference
        val evidence=ref?.evidence ?: DoubleArray(3)
        if(valid.last()==1f) {
            val u=runModel(cal,imageInputs(),36)
            val p=DoubleArray(12){ (u[it]+u[it+12]+u[it+24])/3.0 }
            val visual=doubleArrayOf(p[8]-p[9],p[5]-p[4],p[6]-p[7])
            val scale=doubleArrayOf(60.0,20.0,25.0)
            for(k in 0..2) evidence[k]+=visual[k]*tanh(motion[42+k]*180.0/scale[k])
        }
        val signs=mountSigns(evidence)
        for(i in 0..3)for(k in 0..11)motion[14*i+k]*=signs[k%3]
        fun norm(off:Int)=sqrt((0..2).sumOf{motion[42+off+it].toDouble().pow(2)}).toFloat()
        val phys=if(valid.last()==1f)floatArrayOf(norm(0)*PI.toFloat(),norm(6),norm(9),1f,motion[42],motion[43],motion[44]) else FloatArray(7)
        val feed=imageInputs()
        feed["motion"]=tensor(motion,1,4,14)
        feed["valid"]=tensor(valid,1,4)
        feed["phys"]=tensor(phys,1,7)
        val out=runModel(head,feed,51)
        fun mean(i:Int)=(out[i]+out[i+17]+out[i+34])/3.0
        // The reference-free branch adjusts all 12 visual scores before selecting the command.
        require(recent==null || valid.none { it==1f })
        val extra=recent?.let { motionResidual(it) }
        val scores=DoubleArray(12){exp(mean(it)+(extra?.get(it) ?: 0f))}
        val order=scores.indices.sortedByDescending{scores[it]}
        val a=order[0];val b=order[1]
        val ms=(SystemClock.elapsedRealtime()-start).toDouble()
        val totalScore=scores.sum()
        val pHold=scores[11]/totalScore
        val visOffset=mean(16).coerceIn(0.0,1.0)
        val visProg=(1.0-visOffset).coerceIn(0.0,1.0)
        val plaxQuality=(0.65*pHold+0.35*visProg).coerceIn(0.0,1.0)
        val axis=when(a){4,5->1;6,7->2;8,9->0;else->null}
        val degrees=axis?.let { k ->
            val estimate=mean(12+k)
            // Stage 2 (Locked PLAX with q_ref): exact relative-quaternion corrective angle.
            val direction=if(a==4 || a==7 || a==9) 1 else -1
            if(valid.last()==1f && estimate*direction>=0.5 && motion[42+k]*direction<0) {
                abs(estimate)
            } else {
                // Stage 1 (Blind scan, no q_ref): action-gated visual magnitude reference estimate.
                val rawMag=abs(mean(15)).takeIf { it.isFinite() && it>=2.0 }
                val (lo,hi)=when(a){4,5->6.0 to 22.0; 6,7->6.0 to 25.0; else->12.0 to 40.0}
                val fromVis=lo+(hi-lo)*visOffset
                val blended=if(rawMag!=null) 0.5*rawMag.coerceIn(lo,hi)+0.5*fromVis else fromVis
                blended.coerceIn(lo,hi)
            }
        }
        val offset=if(a in 0..3) (100*visOffset).roundToInt().coerceIn(0,100) else null
        val backend=if(valid.sum()>0) "PLAX鎖定＋IMU" else if(extra!=null) "影像＋IMU" else "純影像"
        Log.i("B7Quant","done ms=$ms backend=$backend q=%.2f deg=%s".format(plaxQuality,degrees?.let{"%.1f".format(it)}?:"-"))
        return Prediction(labels[a],scores[a]/totalScore,labels[b],(scores[a]-scores[b])/totalScore,ms,backend,4,degrees,offset,visProg,plaxQuality)
    }
    @Synchronized override fun close(){recentHead.close();cal.close();head.close();enc.close()}
    companion object {
        fun gray(frame:Bitmap):ByteArray {
            val mini=Bitmap.createScaledBitmap(frame,256,256,true)
            val px=IntArray(65536)
            mini.getPixels(px,0,256,0,0,256,256)
            if(mini!==frame)mini.recycle()
            return ByteArray(65536){(px[it] shr 8).toByte()}
        }
        private fun q(s:XsensDotManager.ImuSample)=doubleArrayOf(s.quatW!!,s.quatX!!,s.quatY!!,s.quatZ!!)
        fun reference(list:List<XsensDotManager.ImuSample>):Reference? {
            val qs=list.filter{it.quatValid}.map{q(it)}
            if(qs.size<30)return null
            var v=qs.first()
            repeat(12){
                val r=DoubleArray(4)
                for(x in qs){
                    val dot=(0..3).sumOf{x[it]*v[it]}
                    for(i in 0..3)r[i]+=dot*x[i]
                }
                val norm=sqrt(r.sumOf{it*it})
                v=DoubleArray(4){r[it]/norm}
            }
            return Reference(v,list.first().appTimestampNs)
        }
        fun mountSigns(e:DoubleArray):FloatArray {
            val options=arrayOf(floatArrayOf(1f,1f,1f),floatArrayOf(-1f,-1f,1f),floatArrayOf(-1f,1f,-1f),floatArrayOf(1f,-1f,-1f))
            return options[options.indices.maxByOrNull { i ->
                (0..2).sumOf{e[it]*options[i][it]} + (if(i==0)0.25 else 0.0)
            }!!]
        }
        fun imu(base:Reference,list:List<XsensDotManager.ImuSample>,now:Long,dt:Double):FloatArray {
            val out=FloatArray(14)
            if(base.broken)return out
            val history=list.filter{it.appTimestampNs in base.start..now && it.quatValid}
            if(history.size<2)return out
            val s=history.last();val prev=history[history.lastIndex-1]
            if(now-s.appTimestampNs>50000000L)return out
            val ref=base.q0
            var continuous=base.continuous
            var last=base.last
            for(sample in history) {
                if(sample.appTimestampNs<=last)continue
                if(sample.appTimestampNs-last>200000000L){base.broken=true;return out}
                last=sample.appTimestampNs
                val cur=q(sample)
                if((0..3).sumOf{cur[it]*continuous[it]}<0)for(k in 0..3)cur[k] = -cur[k]
                continuous=cur
            }
            base.last=last
            base.continuous=continuous
            val delta=if(s.sensorTimestampUs!=null && prev.sensorTimestampUs!=null)(s.sensorTimestampUs-prev.sensorTimestampUs)/1e6 else 0.0
            val gyr=QuaternionKinematics.angularVelocityRadPerSecond(q(prev),q(s),if(delta in 0.001..0.2)delta else (s.appTimestampNs-prev.appTimestampNs)/1e9)?:return out
            val (a,b,c,d)=ref;val (e,f,g,h)=continuous
            val w=a*e+b*f+c*g+d*h;val x=a*f-b*e-c*h+d*g;val y=a*g+b*h-c*e-d*f;val z=a*h-b*g+c*f-d*e
            val n=sqrt(x*x+y*y+z*z)
            val scale=if(n>1e-10)2*atan2(n,w)/(PI*n) else 0.0
            val values=doubleArrayOf(x*scale,y*scale,z*scale,x,y,z,gyr[0],gyr[1],gyr[2],s.freeAccX?:0.0,s.freeAccY?:0.0,s.freeAccZ?:0.0,dt,1.0)
            if(!values.all{it.isFinite()})return out
            return FloatArray(14){values[it].toFloat()}
        }
    }
}
