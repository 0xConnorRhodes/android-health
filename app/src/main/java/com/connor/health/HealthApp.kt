package com.connor.health

import android.app.Application
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import com.connor.health.data.Couch
import com.connor.health.data.FoodLogRepository
import com.connor.health.data.LibraryRepository
import com.connor.health.data.MetricsRepository
import com.connor.health.data.SettingsRepository
import com.connor.health.data.Telemetry

class HealthApp : Application() {
    val couch: Couch by lazy { Couch() }
    val foodLog: FoodLogRepository by lazy { FoodLogRepository(couch) }
    val library: LibraryRepository by lazy { LibraryRepository(couch) }
    val metrics: MetricsRepository by lazy { MetricsRepository(couch) }
    val settings: SettingsRepository by lazy { SettingsRepository(couch) }

    /** Emits once every time the process comes to the foreground — cold
     *  start and every warm relaunch from the launcher/recents. Screens
     *  collect this to refetch on launch, so data written externally while
     *  the app was backgrounded (e.g. an external client logging food)
     *  shows up without the user pulling to refresh. Cold start needs no
     *  signal (ViewModels load in init before the first emission). */
    private val _foregrounded = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val foregrounded: SharedFlow<Unit> = _foregrounded.asSharedFlow()

    override fun onCreate() {
        super.onCreate()
        // Telemetry + crash capture first, so even an early crash is logged.
        Telemetry.init(this)
        Telemetry.flushPendingCrash()
        Telemetry.event("app_open")
        installCrashHandler()
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                Telemetry.event("app_foreground")
                _foregrounded.tryEmit(Unit)
            }

            override fun onStop(owner: LifecycleOwner) {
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
