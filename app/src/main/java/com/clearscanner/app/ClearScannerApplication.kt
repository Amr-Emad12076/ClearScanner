package com.clearscanner.app

import android.app.Application
import com.clearscanner.app.di.AppContainer

class ClearScannerApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
