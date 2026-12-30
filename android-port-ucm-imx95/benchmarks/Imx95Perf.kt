package com.example.test2
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Test
import android.util.Log
import android.os.Debug
import java.io.File
class Imx95Perf {
 val ctx=InstrumentationRegistry.getInstrumentation().targetContext
 fun mark(s:String){
 val mem=File("/proc/self/status").readLines().filter{it.startsWith("VmHWM")||it.startsWith("VmRSS")}
 Log.i("BoardPerf","$s pssKB="+Debug.getPss()+" "+mem)
 }
 @Test fun guide(){
 val seq=List(4){i-> CurrentAnalyzer.Obs(ByteArray(16*65536){((it%256+it/256%256+it/65536*3+i*7)%256).toByte()},i*1000000000L,FloatArray(14))}
 val delta=FloatArray(12){it*.01f}
 mark("guide base")
 CurrentAnalyzer(ctx).use{m->
 mark("guide loaded")
 repeat(4){k->
 val t=System.nanoTime()
 val r=m.predict(seq,delta){Log.i("BoardPerf","encoder "+it+" at "+(System.nanoTime()-t)/1e6)}
 mark("guide $k ms="+(System.nanoTime()-t)/1e6+" "+r.label)
 }}
 }
 @Test fun ef(){
 val clip=FloatArray(32*112*112){((it%112+it/112%112+it/12544*3)%256)/255f}
 mark("ef base")
 M5gLvefAnalyzer(ctx).use{m->
 mark("ef loaded")
 repeat(11){k->
 val t=System.nanoTime()
 val r=m.runClip(clip)
 mark("ef $k ms="+(System.nanoTime()-t)/1e6+" "+r["lvef"])
 }}
 }
}
