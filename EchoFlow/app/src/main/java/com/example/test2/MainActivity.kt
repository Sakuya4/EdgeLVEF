package com.example.test2

import android.annotation.SuppressLint
import android.content.Intent
import android.os.Bundle
import android.webkit.*
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONObject

open class MainActivity:AppCompatActivity() {
    lateinit var panel:WebView
    private val state = JSONObject()
    fun publish(vararg values:Pair<String,Any>) {
        values.forEach { state.put(it.first,it.second) }
        panel.evaluateJavascript("window.update && update($state)",null)
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(findViewById(android.R.id.content)) { view, insets ->
            val bars = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars() or
                androidx.core.view.WindowInsetsCompat.Type.displayCutout())
            view.setPadding(bars.left,bars.top,bars.right,bars.bottom)
            insets
        }
        panel = WebView(this)
        panel.setBackgroundColor(android.graphics.Color.rgb(9,19,31))
        panel.settings.javaScriptEnabled = true
        panel.settings.blockNetworkLoads = true
        panel.settings.mediaPlaybackRequiresUserGesture = false
        panel.settings.allowContentAccess = false
        panel.webViewClient = object: WebViewClient() {
            override fun shouldOverrideUrlLoading(view:WebView, request:WebResourceRequest) = true
            override fun onPageFinished(view:WebView,url:String) = publish()
        }
        panel.addJavascriptInterface(object {
            @JavascriptInterface fun send(action:String) {
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    if (action=="light" || action=="dark") {
                        getSharedPreferences("ui",0).edit().putBoolean("light",action=="light").apply()
                        publish("light" to (action=="light"))
                    } else handle(action)
                }
            }
        },"Echo")
        setContentView(panel)
        panel.loadUrl("file:///android_asset/index.html")
    }
    override fun onResume() {
        super.onResume()
        publish("light" to getSharedPreferences("ui",0).getBoolean("light",false))
    }
    open fun handle(action:String) {
        if (action=="connect") startActivity(Intent(this,AcoScanActivity::class.java))
    }
    override fun onDestroy() {
        panel.destroy()
        super.onDestroy()
    }
}
