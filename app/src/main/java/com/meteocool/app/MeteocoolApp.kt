package com.meteocool.app

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.preference.PreferenceManager
import com.meteocool.BuildConfig
import com.meteocool.R
import com.meteocool.environment.MeteocoolEnvironment
import com.meteocool.location.BackgroundLocationWorker
import com.meteocool.location.service.LocationProviders
import com.meteocool.network.ApiClient
import com.meteocool.notifications.Notifications
import com.meteocool.notifications.RegistrationManager
import com.meteocool.preferences.Prefs
import com.meteocool.push.PushSupport
import com.meteocool.sensors.PressureReader
import com.meteocool.ui.ScreenOrientation
import com.meteocool.widgets.RainWidgetProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import timber.log.Timber
import timber.log.Timber.DebugTree

/** The application object, which also holds the app-wide services. */
class MeteocoolApp : Application() {

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    lateinit var prefs: Prefs
        private set

    lateinit var registration: RegistrationManager
        private set

    // Held here: SharedPreferences keeps its listeners only weakly.
    private val registrationSettingsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key in Prefs.REGISTRATION_SETTINGS) registration.refreshRegistration()
        if (key in setOf(Prefs.NOTIFICATION_INTENSITY, Prefs.BASE_LAYER, Prefs.RADAR_COLOR_MAPPING)) RainWidgetProvider.refresh(this)
    }

    override fun onCreate() {
        super.onCreate()
        Timber.plant(if (BuildConfig.DEBUG) DebugTree() else ReleaseTree())
        ScreenOrientation.install(this)

        prefs = Prefs(this)
        val reset = prefs.resetOldSettings(getSharedPreferences("default", MODE_PRIVATE))
        // Written now, so the settings screen does not write them later and set off the listeners below.
        // Again after a reset: the flag that they were written lives in a file of its own.
        PreferenceManager.setDefaultValues(this, R.xml.root_preferences, reset)
        MeteocoolEnvironment.init(prefs)
        if (BuildConfig.DEBUG) DebugHooks.apply(prefs)
        // Only builds that can receive alerts get a channel to show them on.
        if (PushSupport.available) Notifications.createChannel(this)

        registration = RegistrationManager(
            context = this,
            prefs = prefs,
            api = ApiClient(),
            pressure = PressureReader(this),
            scope = scope,
            currentLocation = { LocationProviders.currentLocation(this) },
        )
        prefs.sp.registerOnSharedPreferenceChangeListener(registrationSettingsListener)

        if (PushSupport.available && !DebugHooks.hasTestToken(prefs)) {
            scope.launch { PushSupport.fetchToken(this@MeteocoolApp)?.let { registration.setToken(it) } }
        }
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                BackgroundLocationWorker.cancel(this@MeteocoolApp)
            }

            override fun onStop(owner: LifecycleOwner) {
                BackgroundLocationWorker.schedule(this@MeteocoolApp, delayFirst = true)
            }
        })
        RainWidgetProvider.schedule(this)
        scope.launch { MeteocoolEnvironment.changes.drop(1).collect {
            stopService(android.content.Intent(this@MeteocoolApp, com.meteocool.weather.RainMonitorService::class.java))
            registration.moveRegistration()
            RainWidgetProvider.refresh(this@MeteocoolApp)
        } }
    }

    /** Warnings and errors only. */
    private class ReleaseTree : Timber.Tree() {
        override fun isLoggable(tag: String?, priority: Int) = priority >= Log.WARN

        override fun log(priority: Int, tag: String?, message: String, t: Throwable?) {
            Log.println(priority, tag ?: "meteocool", message)
        }
    }
}

val Context.app: MeteocoolApp get() = applicationContext as MeteocoolApp
