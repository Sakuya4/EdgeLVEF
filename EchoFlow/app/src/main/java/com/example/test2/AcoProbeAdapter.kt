package com.example.test2

import android.app.AlertDialog
import android.text.InputType
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.recyclerview.widget.RecyclerView
import com.aco.ultrasound.AcoProbe
import com.aco.ultrasound.AcoProbeConnectStatus
import com.example.test2.databinding.ItemAcoProbeBinding

class AcoProbeAdapter : RecyclerView.Adapter<AcoProbeViewHolder>() {

    companion object {
        private const val TAG = "AcoProbeAdapter"
    }

    private var pendingProbe: AcoProbe? = null
    var acoProbeList: MutableList<AcoProbe> = mutableListOf()
    var onFullGuidanceClick: (AcoProbe) -> Unit = {}
    var licenseProvider: () -> String = { "" }
    var onLicenseSaved: (String) -> Unit = {}

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): AcoProbeViewHolder {
        return AcoProbeViewHolder(
            ItemAcoProbeBinding.inflate(LayoutInflater.from(parent.context), parent, false),
            parent.findViewTreeLifecycleOwner()
        )
    }

    override fun getItemCount(): Int {
        return acoProbeList.size
    }

    override fun onBindViewHolder(viewHolder: AcoProbeViewHolder, position: Int) {
        val acoProbe: AcoProbe = acoProbeList[position]
        val binding = viewHolder.viewBinding

        viewHolder.itemView.tag = position

        // 顯示 probe 基本資訊
        binding.nameText.text = acoProbe.getConfig().model.identifier
        binding.ssidText.text = acoProbe.getConfig().ssid
        binding.macText.text = acoProbe.getConfig().mac

        Log.d(
            TAG,
            "bind position=$position, model=${acoProbe.getConfig().model.identifier}, " +
                    "ssid=${acoProbe.getConfig().ssid}, mac=${acoProbe.getConfig().mac}"
        )

        // 預設先掛 error listener
        acoProbe.onErrorListener = { exception ->
            Log.e(TAG, "probe error", exception)
            AlertDialog.Builder(viewHolder.itemView.context)
                .setTitle("探頭連線異常")
                .setMessage(exception.message ?: "Unknown error")
                .show()
        }

        // 連線按鈕：輸入 key / license

        binding.connectButton.setOnClickListener {
            pendingProbe = acoProbe
            if (acoProbe.hasSavedLicenseKey() && acoProbe.connectWithSavedLicenseKey()) {
                Log.d(TAG, "Connecting with SDK saved license key")
                return@setOnClickListener
            }
            pendingProbe = null
            val savedLicense = licenseProvider().trim()
            AlertDialog.Builder(viewHolder.itemView.context)
                .apply {
                    val editText = EditText(viewHolder.itemView.context)
                    editText.inputType = InputType.TYPE_CLASS_TEXT
                    editText.setText(savedLicense)
                    editText.setSelection(editText.text.length)
                    setTitle("探頭授權碼")
                    setView(editText)

                    setPositiveButton("確定") { dialog, _ ->
                        val key = "${editText.text}".trim()
                        onLicenseSaved(key)
                        Log.d(TAG, "Connecting to probe")
                        dialog.dismiss()
                        try {
                            pendingProbe = acoProbe
                            acoProbe.connect(key)
                        } catch (e: Exception) {
                            Log.e(TAG, "connect() throw exception", e)
                            AlertDialog.Builder(viewHolder.itemView.context)
                                .setTitle("連線失敗")
                                .setMessage(e.message ?: "Unknown connect exception")
                                .show()
                        }
                    }

                    if (acoProbe.hasSavedLicenseKey()) {
                        setNeutralButton("清除記憶") { dialog, _ ->
                            acoProbe.forgetLicenseKey()
                            dialog.dismiss()
                        }
                    }

                    setNegativeButton("取消") { dialog, _ ->
                        dialog.dismiss()
                    }
                }
                .show()
        }

        // 中斷連線
        binding.disconnectButton.setOnClickListener {
            Log.d(TAG, "disconnect clicked")
            try {
                acoProbe.disconnect()
            } catch (e: Exception) {
                Log.e(TAG, "disconnect() throw exception", e)
            }
        }

        binding.mvp2GuidanceButton.setOnClickListener {
            Log.d(TAG, "full guidance clicked")
            onFullGuidanceClick(acoProbe)
        }

        // 停止掃描
        binding.stopScanButton.setOnClickListener {
            Log.d(TAG, "stop clicked")
            try {
                acoProbe.stop()
            } catch (e: Exception) {
                Log.e(TAG, "stop() throw exception", e)
            }
        }

        // 觀察連線狀態
        viewHolder.lifecycleOwner?.also { lifecycleOwner ->
            acoProbe.observerConnectStatus(lifecycleOwner) { connectStatus: AcoProbeConnectStatus ->
                Log.d(TAG, "connect status = $connectStatus")

                when (connectStatus) {
                    AcoProbeConnectStatus.DISCONNECTED -> {
                        binding.disconnectButton.visibility = View.GONE
                        binding.connectButton.visibility = View.VISIBLE
                        binding.mvp2GuidanceButton.visibility = View.GONE
                        binding.stopScanButton.visibility = View.GONE
                        binding.streamingLayout.visibility = View.GONE
                    }

                    AcoProbeConnectStatus.CONNECTED -> {
                        if (pendingProbe == acoProbe) {
                            pendingProbe = null
                            onFullGuidanceClick(acoProbe)
                        }
                        binding.disconnectButton.visibility = View.VISIBLE
                        binding.connectButton.visibility = View.GONE
                        binding.streamingLayout.visibility = View.VISIBLE
                        binding.mvp2GuidanceButton.visibility = View.VISIBLE
                        binding.stopScanButton.visibility = View.GONE
                    }

                    AcoProbeConnectStatus.CONNECTING -> {
                        binding.disconnectButton.visibility = View.GONE
                        binding.connectButton.visibility = View.GONE
                        binding.mvp2GuidanceButton.visibility = View.GONE
                        binding.stopScanButton.visibility = View.GONE
                        binding.streamingLayout.visibility = View.GONE
                    }

                    AcoProbeConnectStatus.UNAVAILABLE -> {
                        binding.disconnectButton.visibility = View.GONE
                        binding.connectButton.visibility = View.GONE
                        binding.mvp2GuidanceButton.visibility = View.GONE
                        binding.stopScanButton.visibility = View.GONE
                        binding.streamingLayout.visibility = View.GONE
                    }
                }

                binding.statusText.text = when (connectStatus) {
                    AcoProbeConnectStatus.CONNECTED -> "已連線"
                    AcoProbeConnectStatus.CONNECTING -> "連線中…"
                    AcoProbeConnectStatus.DISCONNECTED -> "尚未連線"
                    AcoProbeConnectStatus.UNAVAILABLE -> "探頭無法使用"
                }
            }

            // 觀察目前是否正在 streaming
            acoProbe.streamingMutableLiveData.observe(lifecycleOwner) { streaming ->
                Log.d(TAG, "streaming = $streaming")
                if (streaming == true) {
                    binding.mvp2GuidanceButton.visibility = View.GONE
                    binding.stopScanButton.visibility = View.VISIBLE
                } else {
                    binding.mvp2GuidanceButton.visibility = View.VISIBLE
                    binding.stopScanButton.visibility = View.GONE
                }
            }
        }
    }
}

