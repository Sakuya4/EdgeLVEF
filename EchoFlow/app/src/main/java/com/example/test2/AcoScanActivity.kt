package com.example.test2

import android.Manifest
import android.content.Intent
import android.content.SharedPreferences
import android.os.Bundle
import android.util.Log
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.DividerItemDecoration
import androidx.recyclerview.widget.LinearLayoutManager
import com.aco.ultrasound.AcoProbe
import com.aco.ultrasound.AcoProbeConnectMethod
import com.aco.ultrasound.AcoProbeDiscoveredListener
import com.aco.ultrasound.AcoUltrasound
import com.example.test2.databinding.ActivityMainBinding

class AcoScanActivity : AppCompatActivity() {

    companion object {
        private const val PREFS_NAME = "aco_scan_prefs"
        private const val PREF_LICENSE = "probe_license"
    }

    private lateinit var binding: ActivityMainBinding
    private var opening = false
    private val probeDiscoveredListener = object : AcoProbeDiscoveredListener {
        override fun onDiscovered(acoProbeList: List<AcoProbe>) {
            acoProbeAdapter.acoProbeList.clear()
            acoProbeAdapter.acoProbeList.addAll(acoProbeList)
            acoProbeAdapter.notifyDataSetChanged()
            binding.probeStatusText.text =
                ProbeDiscoveryStatusText.discovered(acoProbeList.size)
        }
    }
    override fun onResume() {
        super.onResume()
        opening = false
    }
    private val acoProbeAdapter: AcoProbeAdapter = AcoProbeAdapter().apply {
        onFullGuidanceClick = open@{ _: AcoProbe ->
            if (opening) return@open
            opening = true
            AcoUltrasound.stopDiscoverProbes()
            startActivity(
                Intent(this@AcoScanActivity, ScanActivity::class.java)
            )
        }
    }

    private lateinit var prefs: SharedPreferences

    private lateinit var permissionLauncher: ActivityResultLauncher<Array<String>>

    private val requiredPermissions: Array<String> by lazy {
        val base = arrayOf(
            Manifest.permission.CHANGE_WIFI_STATE,
            Manifest.permission.CHANGE_NETWORK_STATE,
            Manifest.permission.ACCESS_WIFI_STATE,
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.ACCESS_NETWORK_STATE,
            Manifest.permission.CHANGE_WIFI_MULTICAST_STATE,
        )
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            base + Manifest.permission.NEARBY_WIFI_DEVICES
        } else {
            base
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        delegate.localNightMode = if (getSharedPreferences("ui",0).getBoolean("light",false))
            androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_NO
        else androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_YES
        super.onCreate(savedInstanceState)
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(findViewById(android.R.id.content)) { view, insets ->
            val bars = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars() or
                androidx.core.view.WindowInsetsCompat.Type.displayCutout())
            view.setPadding(bars.left,bars.top,bars.right,bars.bottom)
            insets
        }

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        binding.probeStatusText.text = ProbeDiscoveryStatusText.idle()

        acoProbeAdapter.licenseProvider = { getSavedLicense() }
        acoProbeAdapter.onLicenseSaved = { saveLicense(it) }

        binding.recyclerView.adapter = acoProbeAdapter
        binding.recyclerView.layoutManager = LinearLayoutManager(this)
        binding.recyclerView.addItemDecoration(
            DividerItemDecoration(this, LinearLayoutManager.VERTICAL)
        )

        Log.d("AcoScanActivity", "Init AcoUltrasound")
        AcoUltrasound.initialize(application, AcoProbeConnectMethod.WIFI_DIRECT)

        AcoUltrasound.registerProbeDiscoveredListener(probeDiscoveredListener)

        permissionLauncher = registerForActivityResult(
            ActivityResultContracts.RequestMultiplePermissions()
        ) { grantMap ->
            for (p in grantMap.keys) {
                Log.d(javaClass.simpleName, "$p: ${grantMap[p]}")
                if (grantMap[p] == false) {
                    binding.startFindProbeButton.text = "搜尋探頭"
                    binding.probeStatusText.text = ProbeDiscoveryStatusText.permissionDenied(p)
                    return@registerForActivityResult
                }
            }
            AcoUltrasound.startDiscoverProbes()
            binding.startFindProbeButton.text = "停止搜尋"
            binding.probeStatusText.text = ProbeDiscoveryStatusText.finding()
        }

        binding.startFindProbeButton.setOnClickListener {
            if (AcoUltrasound.isDiscoveringProbes()) {
                AcoUltrasound.stopDiscoverProbes()
                binding.startFindProbeButton.text = "搜尋探頭"
                binding.probeStatusText.text = ProbeDiscoveryStatusText.stopped()
            } else {
                binding.probeStatusText.text = ProbeDiscoveryStatusText.requestingPermission()
                permissionLauncher.launch(requiredPermissions)
            }
        }

        if (savedInstanceState == null && !AcoUltrasound.isDiscoveringProbes()) {
            binding.startFindProbeButton.performClick()
        }
        onBackPressedDispatcher.addCallback(object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                AlertDialog.Builder(this@AcoScanActivity)
                    .setMessage("要返回首頁嗎？")
                    .setPositiveButton("返回") { d, _ ->
                        d.dismiss()
                        finish()
                    }
                    .setNegativeButton("取消") { d, _ ->
                        d.dismiss()
                    }
                    .create()
                    .show()
            }
        })
    }

    override fun onDestroy() {
        runCatching { AcoUltrasound.unregisterProbeDiscoveredListener() }
        AcoUltrasound.destroy()
        super.onDestroy()
    }

    private fun getSavedLicense(): String {
        return prefs.getString(PREF_LICENSE, "")?.trim().orEmpty()
    }

    private fun saveLicense(license: String) {
        prefs.edit().putString(PREF_LICENSE, license.trim()).apply()
    }
}
