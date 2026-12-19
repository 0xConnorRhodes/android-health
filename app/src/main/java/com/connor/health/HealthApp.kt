package com.connor.health

import android.app.Application
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import com.connor.health.data.Couch
import com.connor.health.data.FoodLogRepository
import com.connor.health.data.HealthDeps
import com.connor.health.data.LibraryRepository
import com.connor.health.data.MetricsRepository
import com.connor.health.data.SettingsRepository
import com.connor.health.data.SettingsStore
import com.connor.health.data.Telemetry

class HealthApp : Application(), HealthDeps {
    val settingsStore: SettingsStore by lazy { SettingsStore(this) }

    /** A settings bundle opened from outside (the synced settings
     *  folder): MainActivity captures the VIEW intent here, the root
     *  lands on Settings, and the import section takes the file with
     *  one approval tap, then this clears. */
    val pendingImportUri = mutableStateOf<android.net.Uri?>(null)

    /** Emits once every time the process comes to the foreground, cold
     *  start and every warm relaunch from the launcher/recents. Screens
     *  collect this to refetch on launch, so data written externally while
     *  the app was backgrounded shows up without the user pulling to
     *  refresh. Cold start needs no signal (ViewModels load in init before
     *  the first emission). */
    private val _foregrounded = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val foregrounded: SharedFlow<Unit> = _foregrounded.asSharedFlow()

    // ---- repositories (singletons; their couch/db accessors are per call)

    val foodLog: FoodLogRepository by lazy { FoodLogRepository(this) }
    val library: LibraryRepository by lazy { LibraryRepository(this) }
    val metrics: MetricsRepository by lazy { MetricsRepository(this) }
    val settings: SettingsRepository by lazy { SettingsRepository(this) }

    // ---- HealthDeps: per-call connection + database name -----------------

    private var couchCache: Pair<Triple<String, String, String>, Couch>? = null

    /** A Couch client built from the current settings. Rebuilt when any
     *  connection field changes; the plain REST client is cheap to make but
     *  reused while the settings stay put. */
    override fun couch(): Couch {
        val s = settingsStore
        val key = Triple(s.couchUrl.value, s.couchUser.value, s.couchPassword.value)
        couchCache?.let { (old, c) -> if (old == key) return c }
        val c = Couch(key.first, key.second, key.third)
        couchCache = key to c
        return c
    }

    /** The user-entered prefix + the fixed suffix, e.g. prefix "health-" +
     *  "food-log". Empty until the user configures it; screens stay gated
     *  off until then. */
    override fun db(suffix: String): String = settingsStore.dbPrefix.value + suffix

    override fun onCreate() {
        super.onCreate()
        // Diagnostics + crash capture first, so even an early crash is
        // recorded when the toggle is on. Both are device-local only.
        Telemetry.init(this) { settingsStore.diagnosticsEnabled.value }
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

    /** Capture every uncaught exception into the local crash record (device
     *  storage only, behind the diagnostics toggle), then defer to the
     *  platform's default handler (terminates process). */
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
