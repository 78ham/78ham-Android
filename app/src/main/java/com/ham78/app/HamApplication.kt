package com.ham78.app

import android.app.Application
import com.ham78.app.util.AppLog

class HamApplication : Application() {

    companion object {
        private const val TAG = "HamApplication"
        @Volatile
        lateinit var instance: HamApplication
            private set
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        AppLog.d(TAG, "78HAM Application started")
    }
}
