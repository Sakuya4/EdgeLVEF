package com.example.test2

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanSettings
import android.bluetooth.le.ScanResult
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import com.xsens.dot.android.sdk.events.XsensDotData
import com.xsens.dot.android.sdk.interfaces.XsensDotDeviceCallback
import com.xsens.dot.android.sdk.interfaces.XsensDotScannerCallback
import com.xsens.dot.android.sdk.models.FilterProfileInfo
import com.xsens.dot.android.sdk.models.XsensDotDevice
import com.xsens.dot.android.sdk.models.XsensDotPayload
import com.xsens.dot.android.sdk.utils.XsensDotScanner
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

class XsensDotManager(
    private val context: Context,
    private val callback: Callback
) : XsensDotScannerCallback, XsensDotDeviceCallback {

    companion object {
        private const val TAG = "XsensDotManager"
        private const val DEFAULT_OUTPUT_RATE = 60
        private const val MAX_BUFFER_SIZE = 18_000
        private const val INVALID_ORIENTATION_LOG_INTERVAL = 30

        private const val DELAY_SET_MODE_MS = 250L
        private const val DELAY_START_MEASURING_MS = 550L
        private const val SCAN_EMPTY_WARNING_MS = 12_000L
        private const val CONNECT_TIMEOUT_MS = 10_000L
        private const val XSENS_MAC_PREFIX = "D4:22:CD"
        private const val XSENS_SERVICE_UUID_PREFIX = "1517"
    }

    data class ScannedDevice(
        val name: String,
        val address: String,
        val rssi: Int
    )

    data class ImuSample(
        val appTimestampNs: Long,
        val sensorTimestampUs: Long? = null,
        val packetCount: Long? = null,
        val status: Int? = null,

        val quatValid: Boolean,
        val quatNorm: Double?,
        val quatW: Double?,
        val quatX: Double?,
        val quatY: Double?,
        val quatZ: Double?,

        val eulerValid: Boolean,
        val eulerX: Double?,
        val eulerY: Double?,
        val eulerZ: Double?,

        val gyroX: Double? = null,
        val gyroY: Double? = null,
        val gyroZ: Double? = null,

        val freeAccX: Double?,
        val freeAccY: Double?,
        val freeAccZ: Double?
    )

    data class MatchResult(
        val imu: ImuSample?,
        val deltaMs: Double,
        val matched: Boolean,
        val reason: String = "closest",
        val alpha: Double? = null,
        val bracketSpanMs: Double? = null
    )

    interface Callback {
        fun onScanResultUpdated(devices: List<ScannedDevice>)
        fun onConnected(address: String)
        fun onDisconnected(address: String)
        fun onImuSample(sample: ImuSample)
        fun onButtonClicked(address: String, timestamp: Long) = Unit
        fun onError(message: String)
    }

    private val mainHandler = Handler(Looper.getMainLooper())

    private val scannedDevices = LinkedHashMap<String, ScannedDevice>()
    private val bluetoothDevices = LinkedHashMap<String, BluetoothDevice>()
    private val imuBuffer = ArrayDeque<ImuSample>()

    private var xsensScanner: XsensDotScanner? = null
    private var connectedDevice: XsensDotDevice? = null
    private var rawBleScanCallback: ScanCallback? = null
    private var scanEmptyWarningRunnable: Runnable? = null
    private var connectTimeoutRunnable: Runnable? = null

    var isConnecting: Boolean = false
        private set

    @Volatile
    var latestImuSample: ImuSample? = null
        private set

    @Volatile
    var receivedSampleCount: Long = 0L
        private set

    var isScanning: Boolean = false
        private set

    var isConnected: Boolean = false
        private set

    var isMeasuring: Boolean = false
        private set

    var connectedAddress: String? = null
        private set

    private var isInitDone: Boolean = false
    private var pendingStartMeasurement: Boolean = false
    private var invalidOrientationCount: Int = 0

    fun startScan() {
        try {
            if (isConnected) {
                Log.d(TAG, "startScan() ignored: device already connected")
                return
            }

            if (isConnecting) {
                internalDisconnect(notify = false)
            }

            if (isScanning) {
                stopScan()
            }

            val btAdapter = (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
            if (btAdapter == null || !btAdapter.isEnabled) {
                callback.onError("平板藍牙未開啟，請先開啟藍牙 (Bluetooth) 再連接 IMU。")
                return
            }

            val locManager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            val locationEnabled = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                locManager?.isLocationEnabled != false
            } else {
                true
            }
            if (!locationEnabled) {
                callback.onError("平板定位服務 (Location/GPS) 未開啟，掃描 Xsens DOT 需開啟定位開關。")
                return
            }

            if (xsensScanner == null) {
                xsensScanner = XsensDotScanner(context, this).apply {
                    setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                }
            }

            scannedDevices.clear()
            bluetoothDevices.clear()
            callback.onScanResultUpdated(emptyList())

            val sdkScanStarted = runCatching { xsensScanner?.startScan() == true }.getOrDefault(false)
            val rawScanStarted = startRawBleScanFallback()
            isScanning = sdkScanStarted || rawScanStarted
            Log.d(TAG, "startScan() -> isScanning=$isScanning (sdk=$sdkScanStarted, raw=$rawScanStarted)")

            if (!isScanning) {
                callback.onError("藍牙掃描啟動失敗，請確認藍牙與附近裝置權限已允許。")
            } else {
                scanEmptyWarningRunnable = Runnable {
                    if (isScanning && scannedDevices.isEmpty()) {
                        callback.onError(
                            "尚未掃描到 Xsens DOT：請按一下感測器電源鍵喚醒（確認燈號閃爍）、開啟藍牙與定位，且未連到其他裝置。"
                        )
                    }
                }
                mainHandler.postDelayed(scanEmptyWarningRunnable!!, SCAN_EMPTY_WARNING_MS)
            }
        } catch (e: Exception) {
            Log.e(TAG, "startScan failed", e)
            callback.onError("startScan failed: ${e.message}")
        }
    }

    fun stopScan() {
        try {
            val stopped = xsensScanner?.stopScan() == true
            stopRawBleScanFallback()
            scanEmptyWarningRunnable?.let { mainHandler.removeCallbacks(it) }
            scanEmptyWarningRunnable = null
            isScanning = false
            Log.d(TAG, "stopScan() -> stopped=$stopped")
        } catch (e: Exception) {
            Log.e(TAG, "stopScan failed", e)
            callback.onError("stopScan failed: ${e.message}")
        }
    }

    fun connectDevice(address: String) {
        try {
            val btDevice = bluetoothDevices[address]
            if (btDevice == null) {
                callback.onError("Device not found: $address")
                return
            }

            stopScan()
            internalDisconnect(notify = false)

            connectedAddress = address
            isConnecting = true
            isConnected = false
            isMeasuring = false
            isInitDone = false
            pendingStartMeasurement = false

            connectedDevice = XsensDotDevice(context, btDevice, this)

            Log.d(TAG, "connectDevice($address)")
            connectedDevice?.connect()
            connectTimeoutRunnable = Runnable {
                if (isConnecting && !isConnected) {
                    Log.w(TAG, "connectDevice($address) timed out after ${CONNECT_TIMEOUT_MS}ms")
                    internalDisconnect(notify = false)
                    callback.onError("IMU 連線逾時 ($address)，請靠近感測器後再按一次 Connect IMU 重試。")
                }
            }.also { mainHandler.postDelayed(it, CONNECT_TIMEOUT_MS) }
        } catch (e: Exception) {
            Log.e(TAG, "connectDevice failed", e)
            callback.onError("connectDevice failed: ${e.message}")
        }
    }

    fun disconnect() {
        internalDisconnect(notify = true)
    }

    private fun internalDisconnect(notify: Boolean) {
        try {
            mainHandler.removeCallbacksAndMessages(null)

            val oldAddress = connectedAddress

            connectTimeoutRunnable = null
            pendingStartMeasurement = false
            isConnecting = false
            isMeasuring = false
            isInitDone = false
            isConnected = false
            connectedAddress = null

            connectedDevice?.disconnect()
            connectedDevice = null

            synchronized(imuBuffer) {
                imuBuffer.clear()
            }
            latestImuSample = null

            if (notify && oldAddress != null) {
                callback.onDisconnected(oldAddress)
            }
        } catch (e: Exception) {
            Log.e(TAG, "disconnect failed", e)
            callback.onError("disconnect failed: ${e.message}")
        }
    }

    fun startQuaternionMeasurement() {
        val device = connectedDevice
        if (device == null || !isConnected) {
            callback.onError("No connected Xsens DOT device")
            return
        }

        pendingStartMeasurement = true

        if (!isInitDone) {
            Log.d(TAG, "startQuaternionMeasurement(): waiting for init done")
            return
        }

        doStartQuaternionMeasurement()
    }

    private fun doStartQuaternionMeasurement() {
        val device = connectedDevice
        if (device == null || !isConnected) {
            callback.onError("Device disconnected before measurement start")
            return
        }

        try {
            mainHandler.removeCallbacksAndMessages(null)
            isMeasuring = false

            Log.d(TAG, "doStartQuaternionMeasurement() begin")

            val rateOk = device.setOutputRate(DEFAULT_OUTPUT_RATE)
            Log.d(TAG, "setOutputRate($DEFAULT_OUTPUT_RATE) -> $rateOk")

            mainHandler.postDelayed({
                try {
                    val d = connectedDevice ?: return@postDelayed
                    invalidOrientationCount = 0
                    d.measurementMode = XsensDotPayload.PAYLOAD_TYPE_COMPLETE_QUATERNION
                    Log.d(TAG, "measurementMode -> COMPLETE_EULER")
                } catch (e: Exception) {
                    Log.e(TAG, "set measurementMode failed", e)
                    callback.onError("set measurementMode failed: ${e.message}")
                }
            }, DELAY_SET_MODE_MS)

            mainHandler.postDelayed({
                try {
                    val d = connectedDevice ?: return@postDelayed
                    val ok = d.startMeasuring()
                    isMeasuring = ok
                    Log.d(TAG, "startMeasuring() -> $ok")

                    if (!ok) {
                        callback.onError("startMeasuring failed")
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "startMeasuring failed", e)
                    callback.onError("startMeasuring failed: ${e.message}")
                }
            }, DELAY_START_MEASURING_MS)

        } catch (e: Exception) {
            Log.e(TAG, "doStartQuaternionMeasurement failed", e)
            callback.onError("startQuaternionMeasurement failed: ${e.message}")
        }
    }

    fun stopMeasurement() {
        try {
            pendingStartMeasurement = false
            mainHandler.removeCallbacksAndMessages(null)

            val ok = connectedDevice?.stopMeasuring() == true
            isMeasuring = false
            Log.d(TAG, "stopMeasurement() -> $ok")
        } catch (e: Exception) {
            Log.e(TAG, "stopMeasurement failed", e)
            callback.onError("stopMeasurement failed: ${e.message}")
        }
    }

    fun release() {
        try {
            stopMeasurement()
            stopScan()
            internalDisconnect(notify = false)
        } catch (_: Exception) {
        }
    }

    @SuppressLint("MissingPermission")
    private fun startRawBleScanFallback(): Boolean {
        if (!hasBluetoothScanPermission()) {
            callback.onError("Bluetooth scan permission is required for Xsens DOT discovery.")
            return false
        }
        val scanner = bluetoothLeScannerOrNull()
        if (scanner == null) {
            Log.e(TAG, "Raw BLE fallback unavailable")
            return false
        }

        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                handleRawBleScanResult(result)
            }

            override fun onBatchScanResults(results: MutableList<ScanResult>) {
                results.forEach { handleRawBleScanResult(it) }
            }

            override fun onScanFailed(errorCode: Int) {
                Log.e(TAG, "Raw BLE scan failed: $errorCode")
            }
        }

        rawBleScanCallback = callback
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()
        return runCatching {
            scanner.startScan(null, settings, callback)
            true
        }.getOrElse {
            rawBleScanCallback = null
            Log.e(TAG, "Raw BLE scan start failed", it)
            false
        }
    }

    @SuppressLint("MissingPermission")
    private fun stopRawBleScanFallback() {
        val callback = rawBleScanCallback ?: return
        rawBleScanCallback = null
        if (!hasBluetoothScanPermission()) return
        runCatching { bluetoothLeScannerOrNull()?.stopScan(callback) }
            .onFailure { Log.e(TAG, "Raw BLE scan stop failed", it) }
    }

    private fun bluetoothLeScannerOrNull() =
        (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)
            ?.adapter
            ?.bluetoothLeScanner

    @SuppressLint("MissingPermission")
    private fun handleRawBleScanResult(result: ScanResult) {
        if (!hasBluetoothConnectPermission()) return
        val device = result.device ?: return
        val address = device.address ?: return

        val advertisedName = result.scanRecord?.deviceName
        val deviceName = runCatching { device.name }.getOrNull()
        val hasXsensUuid = result.scanRecord?.serviceUuids?.any {
            it.uuid.toString().startsWith(XSENS_SERVICE_UUID_PREFIX, ignoreCase = true)
        } == true
        val hasXsensMac = address.startsWith(XSENS_MAC_PREFIX, ignoreCase = true)
        val rawName = advertisedName ?: deviceName
        val name = when {
            !rawName.isNullOrBlank() -> rawName
            hasXsensUuid || hasXsensMac -> "Xsens DOT ($address)"
            else -> return
        }

        val isXsensCandidate = hasXsensUuid || hasXsensMac ||
            name.contains("Xsens", ignoreCase = true) ||
            name.contains("Movella", ignoreCase = true) ||
            name.contains("DOT", ignoreCase = true)
        if (!isXsensCandidate) return
        val existing = scannedDevices[address]
        if (existing != null && existing.name == name) return

        bluetoothDevices[address] = device
        scannedDevices[address] = ScannedDevice(
            name = name,
            address = address,
            rssi = result.rssi
        )

        val sorted = scannedDevices.values.sortedWith(
            compareByDescending<ScannedDevice> {
                it.name.contains("Xsens", ignoreCase = true) ||
                    it.name.contains("DOT", ignoreCase = true) ||
                    it.address.startsWith(XSENS_MAC_PREFIX, ignoreCase = true)
            }.thenByDescending { it.rssi }
        )
        callback.onScanResultUpdated(sorted)
        Log.d(TAG, "Raw BLE device: $name / $address / rssi=${result.rssi}")
    }

    fun snapshotImuBuffer(): List<ImuSample> {
        return synchronized(imuBuffer) { imuBuffer.toList() }
    }

    fun findClosestImu(frameTimestampNs: Long, maxDeltaMs: Double = 120.0): MatchResult {
        val list = snapshotImuBuffer()
        return findClosestImuInList(list, frameTimestampNs, maxDeltaMs)
    }

    fun findClosestImuInList(
        list: List<ImuSample>,
        frameTimestampNs: Long,
        maxDeltaMs: Double = 120.0
    ): MatchResult {

        if (list.isEmpty()) {
            return MatchResult(
                imu = null,
                deltaMs = Double.MAX_VALUE,
                matched = false,
                reason = "no_imu"
            )
        }

        var best: ImuSample? = null
        var bestDeltaNs = Long.MAX_VALUE

        for (sample in list) {
            val delta = abs(sample.appTimestampNs - frameTimestampNs)
            if (delta < bestDeltaNs) {
                bestDeltaNs = delta
                best = sample
            }
        }

        val deltaMs = bestDeltaNs / 1_000_000.0
        return MatchResult(
            imu = best,
            deltaMs = deltaMs,
            matched = deltaMs <= maxDeltaMs,
            reason = "closest"
        )
    }

    fun findPreviousImu(
        frameTimestampNs: Long,
        maxDeltaMs: Double = 40.0
    ): MatchResult {
        val list = snapshotImuBuffer()
        return findPreviousImuInList(list, frameTimestampNs, maxDeltaMs)
    }

    fun findPreviousImuInList(
        list: List<ImuSample>,
        frameTimestampNs: Long,
        maxDeltaMs: Double = 40.0
    ): MatchResult {

        if (list.isEmpty()) {
            return MatchResult(
                imu = null,
                deltaMs = Double.MAX_VALUE,
                matched = false,
                reason = "no_imu"
            )
        }

        var bestPrevious: ImuSample? = null

        for (sample in list) {
            if (sample.appTimestampNs <= frameTimestampNs) {
                bestPrevious = sample
            } else {
                break
            }
        }

        if (bestPrevious == null) {
            return MatchResult(
                imu = null,
                deltaMs = Double.MAX_VALUE,
                matched = false,
                reason = "no_previous_imu"
            )
        }

        val deltaNs = frameTimestampNs - bestPrevious.appTimestampNs
        val deltaMs = deltaNs / 1_000_000.0

        return MatchResult(
            imu = bestPrevious,
            deltaMs = deltaMs,
            matched = deltaMs <= maxDeltaMs,
            reason = if (deltaMs <= maxDeltaMs) "hold_previous" else "previous_too_old"
        )
    }


    fun findAlignedImu(
        frameTimestampNs: Long,
        maxBracketGapMs: Double = 80.0
    ): MatchResult {
        val list = snapshotImuBuffer()
        return findAlignedImuInList(list, frameTimestampNs, maxBracketGapMs)
    }

    fun findAlignedImuInList(
        list: List<ImuSample>,
        frameTimestampNs: Long,
        maxBracketGapMs: Double = 80.0
    ): MatchResult {

        if (list.size < 2) {
            return MatchResult(
                imu = null,
                deltaMs = Double.MAX_VALUE,
                matched = false,
                reason = "imu_samples_lt_2"
            )
        }

        val first = list.first()
        val last = list.last()

        if (frameTimestampNs < first.appTimestampNs) {
            return MatchResult(
                imu = null,
                deltaMs = (first.appTimestampNs - frameTimestampNs) / 1_000_000.0,
                matched = false,
                reason = "frame_older_than_buffer"
            )
        }

        if (frameTimestampNs > last.appTimestampNs) {
            return MatchResult(
                imu = null,
                deltaMs = (frameTimestampNs - last.appTimestampNs) / 1_000_000.0,
                matched = false,
                reason = "waiting_future_imu"
            )
        }

        for (i in 0 until list.size - 1) {
            val before = list[i]
            val after = list[i + 1]

            if (before.appTimestampNs <= frameTimestampNs && frameTimestampNs <= after.appTimestampNs) {
                val gapNs = after.appTimestampNs - before.appTimestampNs
                val gapMs = gapNs / 1_000_000.0

                if (gapNs <= 0L) {
                    return MatchResult(
                        imu = null,
                        deltaMs = Double.MAX_VALUE,
                        matched = false,
                        reason = "invalid_imu_gap"
                    )
                }

                if (gapMs > maxBracketGapMs) {
                    return MatchResult(
                        imu = null,
                        deltaMs = gapMs,
                        matched = false,
                        reason = "imu_gap_too_large",
                        bracketSpanMs = gapMs
                    )
                }

                val alpha =
                    (frameTimestampNs - before.appTimestampNs).toDouble() / gapNs.toDouble()

                val imu = interpolateImu(
                    before = before,
                    after = after,
                    alphaRaw = alpha,
                    targetTimestampNs = frameTimestampNs
                )

                val nearestDeltaMs = min(
                    frameTimestampNs - before.appTimestampNs,
                    after.appTimestampNs - frameTimestampNs
                ) / 1_000_000.0

                return MatchResult(
                    imu = imu,
                    deltaMs = nearestDeltaMs,
                    matched = true,
                    reason = "aligned_slerp",
                    alpha = alpha.coerceIn(0.0, 1.0),
                    bracketSpanMs = gapMs
                )
            }
        }

        return MatchResult(
            imu = null,
            deltaMs = Double.MAX_VALUE,
            matched = false,
            reason = "frame_not_bracketed"
        )
    }

    @SuppressLint("MissingPermission")
    override fun onXsensDotScanned(device: BluetoothDevice, rssi: Int) {
        if (!hasBluetoothConnectPermission()) return
        val address = device.address ?: return
        val name = device.name ?: "Xsens DOT"

        bluetoothDevices[address] = device
        scannedDevices[address] = ScannedDevice(
            name = name,
            address = address,
            rssi = rssi
        )

        callback.onScanResultUpdated(scannedDevices.values.toList())
        Log.d(TAG, "onXsensDotScanned: $name / $address / rssi=$rssi")
    }

    private fun hasBluetoothScanPermission(): Boolean {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_SCAN
            ) == PackageManager.PERMISSION_GRANTED
    }

    private fun hasBluetoothConnectPermission(): Boolean {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_CONNECT
            ) == PackageManager.PERMISSION_GRANTED
    }

    override fun onXsensDotConnectionChanged(address: String, state: Int) {
        Log.d(TAG, "onXsensDotConnectionChanged: $address state=$state")

        when (state) {
            XsensDotDevice.CONN_STATE_CONNECTED -> {
                connectTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
                connectTimeoutRunnable = null
                isConnecting = false
                isConnected = true
                connectedAddress = address
                stopScan()
                callback.onConnected(address)
            }

            XsensDotDevice.CONN_STATE_DISCONNECTED -> {
                connectTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
                connectTimeoutRunnable = null
                isConnecting = false
                isConnected = false
                isMeasuring = false
                isInitDone = false
                pendingStartMeasurement = false
                connectedAddress = null
                synchronized(imuBuffer) {
                    imuBuffer.clear()
                }
                latestImuSample = null
                callback.onDisconnected(address)
            }

            XsensDotDevice.CONN_STATE_CONNECTING,
            XsensDotDevice.CONN_STATE_RECONNECTING,
            XsensDotDevice.CONN_STATE_START_RECONNECTING -> {
                Log.d(TAG, "device connecting/reconnecting...")
            }
        }
    }

    override fun onXsensDotServicesDiscovered(address: String, status: Int) {
        Log.d(TAG, "onXsensDotServicesDiscovered: $address status=$status")
    }

    override fun onXsensDotInitDone(address: String) {
        Log.d(TAG, "onXsensDotInitDone: $address")
        isInitDone = true

        if (pendingStartMeasurement && address == connectedAddress) {
            Log.d(TAG, "pendingStartMeasurement detected after init done")
            doStartQuaternionMeasurement()
        }
    }

    override fun onXsensDotFirmwareVersionRead(address: String, version: String) {
        Log.d(TAG, "onXsensDotFirmwareVersionRead: $address version=$version")
    }

    override fun onXsensDotTagChanged(address: String, tag: String) {
        Log.d(TAG, "onXsensDotTagChanged: $address tag=$tag")
    }

    override fun onXsensDotBatteryChanged(address: String, status: Int, percentage: Int) {
        Log.d(TAG, "onXsensDotBatteryChanged: $address status=$status percentage=$percentage")
    }

    override fun onXsensDotDataChanged(address: String, data: XsensDotData) {
        Log.d(TAG, "onXsensDotDataChanged(): address=$address")

        val appTimestampNs = SystemClock.elapsedRealtimeNanos()
        val quat = data.quat
        val rawEuler = runCatching { data.euler }.getOrNull()
        val rawGyr = runCatching { data.gyr }.getOrNull()
        val quaternion = normalizedQuaternionOrNull(quat)
        val sdkEuler = eulerOrNull(rawEuler)
            ?: quaternion?.let { quaternionToEuler(it[0], it[1], it[2], it[3]) }

        val euler = sdkEuler
        if (euler == null) {
            invalidOrientationCount += 1
            if (invalidOrientationCount == 1 || invalidOrientationCount % INVALID_ORIENTATION_LOG_INTERVAL == 0) {
                Log.e(
                    TAG,
                    "IMU orientation invalid ($invalidOrientationCount): " +
                        "quat=${quat?.joinToString()}, euler=${rawEuler?.joinToString()}, " +
                        "gyr=${rawGyr?.joinToString()}"
                )
            }
            return
        }
        invalidOrientationCount = 0
        val qw = quaternion?.get(0)
        val qx = quaternion?.get(1)
        val qy = quaternion?.get(2)
        val qz = quaternion?.get(3)
        val quatNorm = if (quaternion == null) null else 1.0

        val freeAcc = runCatching { data.freeAcc }.getOrNull()
        val sampleTimeFine = runCatching { data.sampleTimeFine }.getOrNull()

        val packetCount = ++receivedSampleCount

        val sample = ImuSample(
            appTimestampNs = appTimestampNs,
            sensorTimestampUs = sampleTimeFine,
            packetCount = packetCount,
            status = null,

            quatValid = quaternion != null,
            quatNorm = quatNorm,
            quatW = qw,
            quatX = qx,
            quatY = qy,
            quatZ = qz,

            eulerValid = true,
            eulerX = euler.rollDeg,
            eulerY = euler.pitchDeg,
            eulerZ = euler.yawDeg,

            gyroX = rawGyr?.getOrNull(0)?.toDouble(),
            gyroY = rawGyr?.getOrNull(1)?.toDouble(),
            gyroZ = rawGyr?.getOrNull(2)?.toDouble(),

            freeAccX = freeAcc?.getOrNull(0)?.toDouble(),
            freeAccY = freeAcc?.getOrNull(1)?.toDouble(),
            freeAccZ = freeAcc?.getOrNull(2)?.toDouble()
        )

        latestImuSample = sample

        synchronized(imuBuffer) {
            imuBuffer.addLast(sample)
            while (imuBuffer.size > MAX_BUFFER_SIZE) {
                imuBuffer.removeFirst()
            }
        }

        callback.onImuSample(sample)
    }

    override fun onXsensDotButtonClicked(address: String, timestamp: Long) {
        Log.d(TAG, "onXsensDotButtonClicked: $address timestamp=$timestamp")
        callback.onButtonClicked(address, timestamp)
    }

    override fun onXsensDotPowerSavingTriggered(address: String) {
        Log.d(TAG, "onXsensDotPowerSavingTriggered: $address")
    }

    override fun onReadRemoteRssi(address: String, rssi: Int) {
        Log.d(TAG, "onReadRemoteRssi: $address rssi=$rssi")
    }

    override fun onXsensDotOutputRateUpdate(address: String, outputRate: Int) {
        Log.d(TAG, "onXsensDotOutputRateUpdate: $address outputRate=$outputRate")
    }

    override fun onXsensDotFilterProfileUpdate(address: String, filterProfileIndex: Int) {
        Log.d(TAG, "onXsensDotFilterProfileUpdate: $address filterProfileIndex=$filterProfileIndex")
    }

    override fun onXsensDotGetFilterProfileInfo(
        address: String,
        filterProfileInfoList: ArrayList<FilterProfileInfo>
    ) {
        Log.d(TAG, "onXsensDotGetFilterProfileInfo: $address size=${filterProfileInfoList.size}")
    }

    override fun onSyncStatusUpdate(address: String, isSynced: Boolean) {
        Log.d(TAG, "onSyncStatusUpdate: $address isSynced=$isSynced")
    }

    data class Euler(
        val rollDeg: Double,
        val pitchDeg: Double,
        val yawDeg: Double
    )

    private fun normalizedQuaternionOrNull(quat: FloatArray?): DoubleArray? {
        if (quat == null || quat.size < 4) return null
        val w = quat[0].toDouble()
        val x = quat[1].toDouble()
        val y = quat[2].toDouble()
        val z = quat[3].toDouble()
        if (!w.isFinite() || !x.isFinite() || !y.isFinite() || !z.isFinite()) return null
        val norm = sqrt(w * w + x * x + y * y + z * z)
        if (!norm.isFinite() || norm < 1.0e-6) return null
        return doubleArrayOf(w / norm, x / norm, y / norm, z / norm)
    }

    private fun eulerOrNull(euler: DoubleArray?): Euler? {
        if (euler == null || euler.size < 3) return null
        val roll = euler[0]
        val pitch = euler[1]
        val yaw = euler[2]
        if (!roll.isFinite() || !pitch.isFinite() || !yaw.isFinite()) return null
        return Euler(roll, pitch, yaw)
    }

    private fun quaternionToEuler(
        w: Double,
        x: Double,
        y: Double,
        z: Double
    ): Euler {
        val sinrCosp = 2.0 * (w * x + y * z)
        val cosrCosp = 1.0 - 2.0 * (x * x + y * y)
        val roll = atan2(sinrCosp, cosrCosp)

        val sinp = 2.0 * (w * y - z * x)
        val pitch = if (abs(sinp) >= 1.0) {
            Math.copySign(PI / 2.0, sinp)
        } else {
            asin(sinp)
        }

        val sinyCosp = 2.0 * (w * z + x * y)
        val cosyCosp = 1.0 - 2.0 * (y * y + z * z)
        val yaw = atan2(sinyCosp, cosyCosp)

        return Euler(
            rollDeg = Math.toDegrees(roll),
            pitchDeg = Math.toDegrees(pitch),
            yawDeg = Math.toDegrees(yaw)
        )
    }

    private fun interpolateImu(
        before: ImuSample,
        after: ImuSample,
        alphaRaw: Double,
        targetTimestampNs: Long
    ): ImuSample {
        val alpha = alphaRaw.coerceIn(0.0, 1.0)

        val q = slerp(
            doubleArrayOf(
                before.quatW ?: 1.0,
                before.quatX ?: 0.0,
                before.quatY ?: 0.0,
                before.quatZ ?: 0.0
            ),
            doubleArrayOf(
                after.quatW ?: 1.0,
                after.quatX ?: 0.0,
                after.quatY ?: 0.0,
                after.quatZ ?: 0.0
            ),
            alpha
        )

        val euler = quaternionToEuler(q[0], q[1], q[2], q[3])

        val sensorTs = if (before.sensorTimestampUs != null && after.sensorTimestampUs != null) {
            (
                    before.sensorTimestampUs.toDouble() +
                            (after.sensorTimestampUs.toDouble() - before.sensorTimestampUs.toDouble()) * alpha
                    ).toLong()
        } else {
            null
        }

        val packetCount = if (before.packetCount != null && after.packetCount != null) {
            (
                    before.packetCount.toDouble() +
                            (after.packetCount.toDouble() - before.packetCount.toDouble()) * alpha
                    ).toLong()
        } else {
            null
        }

        return ImuSample(
            appTimestampNs = targetTimestampNs,
            sensorTimestampUs = sensorTs,
            packetCount = packetCount,
            status = before.status ?: after.status,

            quatValid = true,
            quatNorm = sqrt(q[0] * q[0] + q[1] * q[1] + q[2] * q[2] + q[3] * q[3]),
            quatW = q[0],
            quatX = q[1],
            quatY = q[2],
            quatZ = q[3],

            eulerValid = true,
            eulerX = euler.rollDeg,
            eulerY = euler.pitchDeg,
            eulerZ = euler.yawDeg,

            gyroX = lerpNullable(before.gyroX, after.gyroX, alpha),
            gyroY = lerpNullable(before.gyroY, after.gyroY, alpha),
            gyroZ = lerpNullable(before.gyroZ, after.gyroZ, alpha),

            freeAccX = lerpNullable(before.freeAccX, after.freeAccX, alpha),
            freeAccY = lerpNullable(before.freeAccY, after.freeAccY, alpha),
            freeAccZ = lerpNullable(before.freeAccZ, after.freeAccZ, alpha)
        )
    }

    private fun lerpNullable(a: Double?, b: Double?, t: Double): Double? {
        if (a == null || b == null) return null
        return a + (b - a) * t
    }

    private fun slerp(q1Raw: DoubleArray, q2Raw: DoubleArray, t: Double): DoubleArray {
        val q1 = normalizeQuat(q1Raw)
        var q2 = normalizeQuat(q2Raw)

        var dot = q1[0] * q2[0] + q1[1] * q2[1] + q1[2] * q2[2] + q1[3] * q2[3]

        if (dot < 0.0) {
            dot = -dot
            q2 = doubleArrayOf(-q2[0], -q2[1], -q2[2], -q2[3])
        }

        if (dot > 0.9995) {
            val out = doubleArrayOf(
                q1[0] + t * (q2[0] - q1[0]),
                q1[1] + t * (q2[1] - q1[1]),
                q1[2] + t * (q2[2] - q1[2]),
                q1[3] + t * (q2[3] - q1[3])
            )
            return normalizeQuat(out)
        }

        val theta0 = acos(dot.coerceIn(-1.0, 1.0))
        val theta = theta0 * t
        val sinTheta = sin(theta)
        val sinTheta0 = sin(theta0)

        val s0 = cos(theta) - dot * sinTheta / sinTheta0
        val s1 = sinTheta / sinTheta0

        return normalizeQuat(
            doubleArrayOf(
                s0 * q1[0] + s1 * q2[0],
                s0 * q1[1] + s1 * q2[1],
                s0 * q1[2] + s1 * q2[2],
                s0 * q1[3] + s1 * q2[3]
            )
        )
    }

    private fun normalizeQuat(q: DoubleArray): DoubleArray {
        val n = sqrt(q[0] * q[0] + q[1] * q[1] + q[2] * q[2] + q[3] * q[3])
        if (n <= 1e-12) {
            return doubleArrayOf(1.0, 0.0, 0.0, 0.0)
        }
        return doubleArrayOf(q[0] / n, q[1] / n, q[2] / n, q[3] / n)
    }
}
