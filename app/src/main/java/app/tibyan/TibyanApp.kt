package app.tibyan

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import app.tibyan.notify.Notifier
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class TibyanApp : Application(), Configuration.Provider {
    @Inject lateinit var workerFactory: HiltWorkerFactory

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(workerFactory).build()

    override fun onCreate() {
        super.onCreate()
        // The language-model process (":llm") only runs the model: no notifications, no background work.
        if (Application.getProcessName().endsWith(":llm")) return
        Notifier.createChannels(this)
        app.tibyan.work.Work.scheduleDaily(this)
    }
}
