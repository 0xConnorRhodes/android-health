package com.connor.health

import android.app.Application
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.connor.health.data.AgentClient
import com.connor.health.data.Couch
import com.connor.health.data.FoodLogRepository
import com.connor.health.data.LibraryRepository
import com.connor.health.data.SettingsRepository
import com.connor.health.data.Telemetry
import com.connor.health.notifications.AppVisibility
import com.connor.health.notifications.ChatNotifier

class HealthApp : Application() {
    val couch: Couch by lazy { Couch() }
    val foodLog: FoodLogRepository by lazy { FoodLogRepository(couch) }
    val library: LibraryRepository by lazy { LibraryRepository(couch) }
    val agent: AgentClient by lazy { AgentClient() }
    val settings: SettingsRepository by lazy { SettingsRepository(couch) }

    override fun onCreate() {
        super.onCreate()
        // Telemetry + crash capture first, so even an early crash is logged.
        Telemetry.init(this)
        Telemetry.flushPendingCrash()
        Telemetry.event("app_open")
        installCrashHandler()
        ChatNotifier.ensureChannel(this)
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                AppVisibility.inForeground = true
            }

            override fun onStop(owner: LifecycleOwner) {
                AppVisibility.inForeground = false
                AppVisibility.markBackgrounded()
                Telemetry.event("app_background")
            }
        })
    }

    /** Capture every uncaught exception, ship the stack trace to the telemetry
     *  DB, then defer to the platform's default handler (terminates process).
     *  The report is persisted locally first so it survives even if the network
     *  call fails mid-crash. */
    private fun installCrashHandler() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching { Telemetry.reportCrash(thread, throwable) }
            previous?.uncaughtException(thread, throwable)
        }
    }

    companion object {
        fun get(app: Application): HealthApp = app as HealthApp
    }
}
