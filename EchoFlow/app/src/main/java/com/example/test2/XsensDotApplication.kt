package com.example.test2

import android.app.Application
import android.util.Log
import com.xsens.dot.android.sdk.XsensDotSdk

class XsensDotApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        initXsensDotSdk()
    }

    private fun initXsensDotSdk() {
        val version = XsensDotSdk.getSdkVersion()
        Log.i(TAG, "initXsensDotSdk() - version=$version")

        XsensDotSdk.setDebugEnabled(true)
        XsensDotSdk.setReconnectEnabled(true)
    }

    companion object {
        private const val TAG = "XsensDotApplication"
    }
}