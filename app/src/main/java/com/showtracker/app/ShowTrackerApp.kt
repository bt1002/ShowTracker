package com.showtracker.app

import android.app.Application
import com.showtracker.app.sync.Notifier
import com.showtracker.app.sync.RefreshWorker

class ShowTrackerApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Notifier.createChannels(this)
        RefreshWorker.schedule(this)
    }
}
