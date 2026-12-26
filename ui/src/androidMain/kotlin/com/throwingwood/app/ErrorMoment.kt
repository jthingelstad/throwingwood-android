package com.throwingwood.app

import android.app.Activity
import android.app.Application
import android.content.ComponentCallbacks2
import android.content.res.Configuration
import android.net.ConnectivityManager
import android.net.Network
import android.os.Build
import android.os.Bundle
import android.os.Debug
import android.os.Process
import android.os.SystemClock
import com.throwingwood.pitch.Crumbs
import com.throwingwood.pitch.ErrorDetail
import org.json.JSONObject
import kotlin.math.roundToInt

/**
 * The device's side of an error report's `context` (the web's pageContext, src/net/crumbs.js),
 * and the crumbs only the app sees: the app going to the background and back, the network
 * going and coming, and Android's memory warnings. Never the device's model, locale or
 * anything of the player's: its class (phone or tablet), the OS's version, the window's
 * size in dp, the memory the app uses.
 */
object ErrorMoment {
    @Volatile private var app: Application? = null
    @Volatile private var started = 0
    @Volatile private var turning = false
    @Volatile private var online: Boolean? = null
    @Volatile private var pressure = "normal"

    /** Android's trim level as the report's `pressure`, or null for the app merely going out of sight. */
    fun pressureOf(level: Int): String? = when {
        level == ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN -> null
        level >= 80 || level == 15 -> "critical" // 80: COMPLETE, 15: RUNNING_CRITICAL, both deprecated names
        else -> "warning"
    }

    fun start(application: Application) {
        if (app != null) return
        app = application
        application.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            // a rotation stops one activity and starts the next: not the app leaving the screen
            override fun onActivityStarted(activity: Activity) {
                if (started++ == 0 && !turning) Crumbs.add("page", "visible")
                turning = false
            }
            override fun onActivityStopped(activity: Activity) {
                turning = activity.isChangingConfigurations
                if (--started == 0 && !turning) Crumbs.add("page", "hidden")
            }
            override fun onActivityCreated(activity: Activity, state: Bundle?) {}
            override fun onActivityResumed(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
        application.registerComponentCallbacks(object : ComponentCallbacks2 {
            override fun onTrimMemory(level: Int) {
                pressure = pressureOf(level) ?: return
                Crumbs.add("page", "memory")
            }
            @Deprecated("Deprecated in Java")
            override fun onLowMemory() { pressure = "critical"; Crumbs.add("page", "memory") }
            override fun onConfigurationChanged(config: Configuration) {}
        })
        runCatching {
            val manager=application.getSystemService(ConnectivityManager::class.java)
            com.throwingwood.app.Network.probe={manager.activeNetwork!=null}
            com.throwingwood.app.Network.look()
            manager.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) = changed(true)
                override fun onLost(network: Network) = changed(false)
            })
        }
    }

    private fun changed(now: Boolean) {
        com.throwingwood.app.Network.online = now
        if (online == now) return
        online = now
        Crumbs.add("page", if (now) "online" else "offline")
    }

    /** The moment as the device says it: each field only when known. */
    fun context(): JSONObject {
        val c = JSONObject()
        runCatching {
            c.put("since", maxOf(0L, SystemClock.elapsedRealtime() - Process.getStartElapsedRealtime()))
            c.put("hidden", started == 0)
            online?.let { c.put("online", it) }
            Build.VERSION.RELEASE?.takeIf { ErrorDetail.CONTEXT_FIELDS.getValue("osVersion")(it) }?.let { c.put("osVersion", it) }
            app?.resources?.let { res ->
                val config = res.configuration
                c.put("device", if (config.smallestScreenWidthDp >= 600) "tablet" else "phone")
                if (config.screenWidthDp > 0 && config.screenHeightDp > 0)
                    c.put("viewport", JSONObject().put("w", minOf(config.screenWidthDp, 20000)).put("h", minOf(config.screenHeightDp, 20000)))
                c.put("dpr", (minOf(res.displayMetrics.density, 10f) * 100).roundToInt() / 100.0)
            }
            val runtime = Runtime.getRuntime()
            val used = runtime.totalMemory() - runtime.freeMemory() + Debug.getNativeHeapAllocatedSize()
            c.put("heap", minOf(used / 1_048_576L, 1_000_000L))
            c.put("pressure", pressure)
        }
        return c
    }
}
