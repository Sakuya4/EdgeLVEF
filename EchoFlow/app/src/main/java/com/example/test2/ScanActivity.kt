package com.example.test2

import android.Manifest
import android.graphics.Bitmap
import android.os.*
import android.view.ViewGroup
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import com.aco.ultrasound.*
import com.example.test2.application.Session
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt
import org.json.JSONArray
import org.json.JSONObject

class ScanActivity:MainActivity(), XsensDotManager.Callback {
    private val imu by lazy { XsensDotManager(this,this) }
    private val models by lazy { LocalModels(applicationContext,imu) }
    private val session by lazy { Session(models) }
    private val worker = Executors.newSingleThreadExecutor()
    private val busy = AtomicBoolean()
    private val main = Handler(Looper.getMainLooper())
    private lateinit var preview:ImageView
    private var probe:AcoProbe? = null
    private val adjust = mutableMapOf<String,(Int)->Unit>()
    private var scanMode: AcoUltrasoundScanMode? = null
    private var depthMm = 0
    private var pendingMode: AcoUltrasoundScanMode? = null
    private val guiding get() = scanMode == AcoUltrasoundScanMode.B_MODE && pendingMode == null
    @Volatile private var epoch = 0
    @Volatile private var active = false
    @Volatile private var last = 0L
    private var accepted = 0L
    private var measuring = false
    private var frozen = false
    private var confirmed = false
    private var cueTime = 0L
    private var motion = MotionFeedback()
    private var lastMotionSample = 0L
    private var moving = false
    private var motionVersion = 0
    private val voice = VoiceGuide(this) {
        if (!isDestroyed) {
            panel.evaluateJavascript("window.voiceUnavailable?.()",null)
            onError("請先安裝離線中文語音")
        }
    }

    private fun clearAdvice(reason:String) {
        motionVersion++
        confirmed=false
        cueTime=0
        worker.execute { session.pauseMotion() }
        voice.say("")
        publish("cue" to "", "ready" to false,"message" to reason)
    }

    private fun feedback(frame:Bitmap,at:Long) {
        if(at-lastMotionSample<90000000L) return
        lastMotionSample=at
        val mini=Bitmap.createScaledBitmap(frame,24,24,true)
        val pixels=IntArray(576)
        mini.getPixels(pixels,0,24,0,0,24,24)
        if (mini!==frame) mini.recycle()
        val sample=imu.latestImuSample
        val q=sample?.takeIf { imu.isConnected && it.quatValid &&
            now()-it.appTimestampNs in 0..200000000L && it.quatW!=null && it.quatX!=null &&
            it.quatY!=null && it.quatZ!=null }?.let {
                doubleArrayOf(it.quatW!!,it.quatX!!,it.quatY!!,it.quatZ!!)
            }
        val reading=motion.update(at/1000000L,pixels,q)
        if (moving!=reading.moving) {
            moving=reading.moving
            if (!measuring) {
                if (moving) clearAdvice("偵測到變化，請停穩探頭")
                else publish("message" to "已停穩，重新分析中")
            }
        }
        val delta=reading.degrees?.let { (it*10).roundToInt()/10.0 } ?: -1.0
        panel.evaluateJavascript("window.motionUpdate && motionUpdate($delta,${(reading.change*1000).roundToInt()/10.0},$moving)",null)
    }
    private fun now() = SystemClock.elapsedRealtimeNanos()

    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        probe = AcoUltrasound.getConnectedProbe()
        val p = probe ?: return finish()
        (panel.parent as ViewGroup).removeView(panel)
        preview = EchoPreview(this)
        preview.setBackgroundColor(android.graphics.Color.BLACK)
        val row = resources.configuration.screenWidthDp >= 740 && resources.configuration.orientation == 2
        setContentView(LinearLayout(this).apply {
            orientation = if (row) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            fun slot(weight:Float) = if (row) LinearLayout.LayoutParams(0,-1,weight) else LinearLayout.LayoutParams(-1,0,weight)
            addView(preview,slot(1.35f))
            addView(panel,slot(1f))
        })
        publish("scan" to true)
        p.observerConnectStatus(this) {
            if (it == AcoProbeConnectStatus.DISCONNECTED || it == AcoProbeConnectStatus.UNAVAILABLE) {
                invalidateScan("探頭已斷線")
                finish()
            }
        }
        p.observerScanModeChange(this) { mode ->
            if (mode != scanMode || mode == pendingMode) {
                scanMode = mode
                if (mode == pendingMode) pendingMode = null
                invalidateScan(if (guiding) "重新收集 B 模式影像" else "血流掃描中，模型已暫停")
                publish("mode" to mode.name)
                publishColorMap(p)
            }
        }
        p.observerStatusChange(this) { status ->
            publish(
                "battery" to status.batteryLevel,
                "temp" to status.temperature,
                "stats" to "電量 ${status.batteryLevel}% · ${status.temperature} °C · MI ${status.mi} · TIS ${status.tis} · TIB ${status.tib} · TIC ${status.tic}"
            )
        }
        p.onProbeConditionListener = { cond ->
            main.post {
                if (!isDestroyed) {
                    val alert = when (cond) {
                        is AcoProbeCondition.ThermalThrottling -> "探頭溫度偏高，影格率受限，建議先凍結降溫"
                        is AcoProbeCondition.TemperatureHigh -> "探頭溫度接近上限，請暫停掃描降溫"
                        is AcoProbeCondition.FirmwareError -> "探頭韌體異常，請重新連線或檢查探頭"
                        is AcoProbeCondition.Recovered -> ""
                    }
                    publish("condition" to alert)
                }
            }
        }
        p.observerParametersChange(this) { params ->
            val values = JSONObject()
            val limits = JSONObject()
            val presets = JSONArray()
            adjust.clear()
            fun control(key:String, param:AcoProbeParameter, set:(Int)->Unit) {
                val lo = kotlin.math.ceil(param.min.toDouble()).toInt()
                val hi = kotlin.math.floor(param.max.toDouble()).toInt()
                val step = param.step.roundToInt().coerceAtLeast(1)
                values.put(key,param.value.roundToInt())
                if (hi <= lo) return
                limits.put(key,JSONArray(listOf(lo,hi,step)))
                adjust[key] = { value ->
                    require(value in lo..hi && (value-lo)%step==0)
                    set(value)
                }
            }
            depthMm = params.depth.value.toInt()
            control("depth",params.depth,p::setDepth)
            control("gain",params.gain,p::setGain)
            control("preset",params.preset,p::setPreset)
            params.preset.menu?.forEach { (id,name) ->
                id.toIntOrNull()?.let { presets.put(JSONObject().put("id",it).put("name",name)) }
            }
            control("cfmGain",params.cfm.gain,p::setCfmGain)
            control("scale",params.cfm.scale,p::setCfmScale)
            control("baseline",params.cfm.baseline,p::setCfmBaseLine)
            control("wall",params.cfm.wallFilter,p::setCfmWallFilter)
            control("reject",params.cfm.rejection,p::setCfmRejection)
            control("steer",params.cfm.steering,p::setCfmSteering)
            control("map",params.cfm.colorMap,p::setCfmColorMap)
            publish("values" to values,"limits" to limits,"presets" to presets)
            publishColorMap(p)
        }
        p.onErrorListener = { e -> main.post {
            if (!isDestroyed) {
                pendingMode = null
                invalidateScan("探頭回報錯誤")
                onError(e.message ?: "探頭操作失敗")
            }
        } }
        p.onStreamingListener = { if (active) frame(it.bitmap) }
    }

    private fun publishColorMap(p: AcoProbe) {
        val colors = runCatching { p.getCfmColorMapColors() }.getOrNull()
        val arr = JSONArray()
        if (colors != null && colors.isNotEmpty()) {
            val step = (colors.size / 12).coerceAtLeast(1)
            var idx = 0
            while (idx < colors.size) {
                arr.put(String.format("#%06X", colors[idx] and 0xFFFFFF))
                idx += step
            }
        }
        publish("colorMap" to arr)
    }

    private fun invalidateScan(message:String) {
        epoch++
        motion=MotionFeedback()
        moving=false
        cueTime=0
        voice.say("")
        panel.evaluateJavascript("window.motionUpdate && motionUpdate(-1,0,false)",null)
        last=0
        confirmed=false
        measuring=false
        models.clearPlaxReference()
        worker.execute { session.reset() }
        publish("message" to message,"cue" to "","ready" to false,"recording" to false,
            "result" to "","source" to "","frozen" to frozen,
            "targetDeg" to JSONObject.NULL,"visProg" to JSONObject.NULL,"quality" to JSONObject.NULL)
    }
    private val watch = object:Runnable {
        override fun run() {
            if (active && last!=0L && now()-last>750000000L) {
                invalidateScan("影像中斷，請檢查探頭")
                preview.setImageDrawable(null)
            }
            if (active && !measuring && cueTime!=0L && now()-cueTime>3000000000L) {
                clearAdvice("提示已過期，請停穩等待")
            }
            main.postDelayed(this,250)
        }
    }
    private fun resumeStream() {
        frozen=false
        invalidateScan("等待探頭影像")
        active=true
        runCatching { probe?.streaming() }.onFailure {
            active=false
            frozen=true
            invalidateScan("無法接收影像，請重試")
        }
    }
    override fun onStart() {
        super.onStart()
        if (probe!=null) {
            resumeStream()
            main.post(watch)
        }
    }
    override fun onStop() {
        active=false
        main.removeCallbacks(watch)
        invalidateScan("已暫停")
        if (::preview.isInitialized) preview.setImageDrawable(null)
        runCatching { probe?.stop() }
        super.onStop()
    }


    private fun frame(bitmap:Bitmap) {
        val id=epoch
        val at=now()
        if (last!=0L && at-last>750000000L) {
            main.post { if (epoch==id) invalidateScan("影像中斷，重新引導") }
            return
        }
        val first=last==0L
        last=at
        if (at-accepted<67000000L) return
        accepted=at
        val copy=bitmap.copy(Bitmap.Config.ARGB_8888,false) ?: return
        main.post {
            if (!active || epoch!=id) return@post
            preview.setImageBitmap(copy)
            if (!guiding) {
                if (first && pendingMode == null && scanMode!=null) publish("message" to "血流掃描中，模型已暫停")
                return@post
            }
            feedback(copy,at)
            if (moving && !measuring) return@post
            val version=motionVersion
            if (first) publish("message" to "保持平穩，正在分析影像")
            if (!busy.compareAndSet(false,true)) return@post
            worker.execute {
                try {
                    if (epoch!=id) return@execute
                    if (session.recording) {
                        val result=session.record(M5gLvefAnalyzer.prepare(copy),at) { ms ->
                            main.post { if (id==epoch && measuring) publish("elapsed" to ms) }
                        }
                        if (result!=null) main.post {
                            if (epoch==id) {
                                measuring=false
                                publish("result" to "%.1f%%".format(result),"recording" to false,"message" to "已恢復自動引導")
                            }
                        }
                    } else {
                        val started=now()
                        val cue=session.guide(CurrentAnalyzer.gray(copy),at)
                        val elapsed=(now()-started)/1000000L
                        val ready=session.ready
                        if (cue!=null) main.post advice@{
                            if (epoch==id && !measuring && version==motionVersion && !moving) {
                                val age=now()-at
                                publish("latency" to age/1000000L,"inference" to elapsed)
                                if (age>3000000000L) {
                                    clearAdvice("分析逾時，請停穩等待")
                                    return@advice
                                }
                                cueTime=at
                                val wasConfirmed=confirmed
                                confirmed=ready && now()-at<3000000000L
                                if (confirmed && !wasConfirmed && imu.isConnected) models.lockPlaxReference()
                                publish(
                                    "cue" to cue.label,
                                    "source" to cue.source,
                                    "ready" to confirmed,
                                    "targetDeg" to (cue.targetDeg ?: JSONObject.NULL),
                                    "visProg" to (cue.visProg ?: JSONObject.NULL),
                                    "quality" to (cue.quality ?: JSONObject.NULL)
                                )
                            }
                        }
                    }
                } catch (e:Exception) {
                    android.util.Log.e("EchoFlow","Inference failed",e)
                    main.post { if (epoch==id) invalidateScan("分析失敗，重新收集影像") }
                } finally { busy.set(false) }
            }
        }
    }

    override fun handle(action:String) {
        if (action.startsWith("speak:")) {
            val text=action.removePrefix("speak:")
            if (text.isEmpty() || (active && guiding && !frozen)) voice.say(text)
            return
        }
        if (action=="zero") { motion.zero(); return }
        if (measuring && action!="cancel") return
        when (action) {
            "measure" -> if (guiding && active && !moving && confirmed && now()-cueTime<=3000000000L && now()-last<750000000L) {
                cueTime=0
                measuring=true
                confirmed=false
                publish("elapsed" to 0,"recording" to true,"ready" to false,"result" to "","cue" to "","message" to "保持探頭穩定 · 擷取 5.5 秒後推論")
                val id=epoch
                worker.execute {
                    if (!session.start()) main.post { if (epoch==id) invalidateScan("請重新確認切面") }
                }
            }
            "cancel" -> invalidateScan("已取消，重新引導")
            "freeze" -> runCatching {
                if (frozen) {
                    if (probe?.streamingMutableLiveData?.value != true) resumeStream()
                    else {
                        probe?.unFreeze()
                        frozen=false
                        invalidateScan("等待探頭影像")
                        active=true
                    }
                } else {
                    probe?.freeze()
                    active=false
                    frozen=true
                    invalidateScan("影像已凍結")
                }
            }.onFailure { onError("無法切換凍結狀態") }
            "imu" -> if (imu.isConnected) imu.disconnect() else if (Build.VERSION.SDK_INT>=31)
                permissions.launch(arrayOf(Manifest.permission.BLUETOOTH_SCAN,Manifest.permission.BLUETOOTH_CONNECT))
                else scanImu()
            "exit" -> finish()
            else -> if (active) configureProbe(action)
        }
    }

    private fun configureProbe(action:String) {
        val p = probe ?: return
        val parts = action.split(':')
        val flow = scanMode == AcoUltrasoundScanMode.COLOR_MODE || scanMode == AcoUltrasoundScanMode.POWER_MODE
        runCatching {
            when(parts.first()) {
                "mode" -> {
                    val target = AcoUltrasoundScanMode.valueOf(parts[1])
                    if (target == scanMode && pendingMode == null) return
                    pendingMode = target
                    invalidateScan("切換掃描模式中")
                    require(target in listOf(AcoUltrasoundScanMode.B_MODE,AcoUltrasoundScanMode.COLOR_MODE,AcoUltrasoundScanMode.POWER_MODE))
                    p.setScanMode(target)
                    main.postDelayed({
                        if (!isDestroyed && pendingMode == target) {
                            pendingMode = null
                            scanMode = p.getScanMode()
                            publish("mode" to scanMode?.name.orEmpty())
                            invalidateScan("請核對探頭目前掃描模式")
                        }
                    },3000)
                }
                "set" -> {
                    val key = parts[1]
                    require(flow || key in listOf("gain","preset","depth"))
                    invalidateScan("更新探頭設定")
                    adjust.getValue(key)(parts[2].toInt())
                }
                "roi" -> {
                    require(flow && parts.size==5)
                    val (x,y,r,b) = parts.drop(1).map { it.toInt() }
                    require(x>=0 && x<r && r<=255 && y>=0 && y<b && b<=depthMm)
                    invalidateScan("更新取樣框")
                    p.setCfmRoi(AcoProbeRoi(x.toFloat(),y.toFloat(),r.toFloat(),b.toFloat()))
                }
            }
        }.onFailure {
            pendingMode = null
            onError("探頭未接受設定，請檢查模式與範圍")
        }
    }

    private val permissions=registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (it.values.all { allowed -> allowed }) scanImu() else onError("未授權藍牙，使用影像引導")
    }
    private val devices=mutableListOf<XsensDotManager.ScannedDevice>()
    private var list:ArrayAdapter<String>?=null
    private fun scanImu() {
        devices.clear()
        list=ArrayAdapter(this,android.R.layout.simple_list_item_1,mutableListOf<String>())
        AlertDialog.Builder(this).setTitle("搜尋 Xsens DOT").setAdapter(list) { _,i ->
            imu.stopScan()
            imu.connectDevice(devices[i].address)
        }.setNegativeButton("取消",null).setOnDismissListener { imu.stopScan() }.show()
        imu.startScan()
    }
    override fun onScanResultUpdated(devices:List<XsensDotManager.ScannedDevice>) {
        runOnUiThread {
            this.devices.clear()
            this.devices.addAll(devices)
            list?.clear()
            list?.addAll(devices.map { it.name+" · "+it.address })
        }
    }
    override fun onConnected(address:String) { runOnUiThread {
        if (isDestroyed) return@runOnUiThread
        motion.zero()
        imu.startQuaternionMeasurement()
        publish("imu" to true)
    } }
    override fun onDisconnected(address:String) { runOnUiThread {
        if (!isDestroyed) {
            motion=MotionFeedback()
            panel.evaluateJavascript("window.motionUpdate && motionUpdate(-1,0,false)",null)
            if (active && guiding && !measuring) clearAdvice("IMU 已斷線，切換純影像")
            publish("imu" to false,"source" to if (last!=0L) "純影像" else "")
        }
    } }
    override fun onImuSample(sample:XsensDotManager.ImuSample) = Unit
    override fun onError(message:String) { runOnUiThread { Toast.makeText(this,message,Toast.LENGTH_LONG).show() } }
    override fun onDestroy() {
        active=false
        epoch++
        probe?.onStreamingListener = {}
        probe?.onErrorListener = {}
        probe?.onProbeConditionListener = {}
        voice.close()
        imu.release()
        worker.execute { models.close() }
        worker.shutdown()
        super.onDestroy()
    }
}

