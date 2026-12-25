package com.sahl.clock

import android.app.Application

class ClockApp : Application() {
    override fun onCreate() {
        super.onCreate()
        SahlNotif.ensureChannels(this)
    }
}
