package com.tuyaos.launcher

import android.app.Application
import com.tuyaos.launcher.data.TuyaSettings

class TuyaApp : Application() {
    lateinit var settings: TuyaSettings
        private set

    override fun onCreate() {
        super.onCreate()
        instance = this
        settings = TuyaSettings(this)
    }

    companion object {
        lateinit var instance: TuyaApp
            private set
    }
}
