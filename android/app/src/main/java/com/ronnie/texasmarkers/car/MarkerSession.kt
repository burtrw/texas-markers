package com.ronnie.texasmarkers.car

import android.content.Intent
import android.os.SystemClock
import androidx.car.app.Screen
import androidx.car.app.ScreenManager
import androidx.car.app.Session
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.ronnie.texasmarkers.DriveService
import com.ronnie.texasmarkers.MarkerTracker

/**
 * One drive on the Android Auto screen: lives from when you open the app there until
 * Android Auto disconnects or you leave the app. The tracking itself is in [MarkerTracker].
 */
class MarkerSession : Session(), DefaultLifecycleObserver {
    lateinit var tracker: MarkerTracker
        private set
    private var lastScreenRefresh = 0L

    override fun onCreateScreen(intent: Intent): Screen {
        lifecycle.addObserver(this)
        // If phone-only drive mode is running (e.g. Bluetooth started it), the car screen takes over.
        DriveService.stop(carContext)
        tracker = MarkerTracker(carContext) { important -> refreshScreen(force = important) }
        tracker.start()
        return NearbyScreen(carContext, this)
    }

    override fun onDestroy(owner: LifecycleOwner) {
        tracker.stop()
    }

    private fun refreshScreen(force: Boolean) {
        val now = SystemClock.elapsedRealtime()
        if (!force && now - lastScreenRefresh < 5_000) return
        lastScreenRefresh = now
        carContext.getCarService(ScreenManager::class.java).top.invalidate()
    }
}
