package com.ronnie.texasmarkers

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import java.util.concurrent.Executors

/**
 * The heart of the app, shared by the Android Auto screen and the phone-only drive mode:
 * follows GPS, keeps the list of nearby markers, and decides which one to read aloud.
 *
 * Crossing a county line reads "Now entering … County" and a few facts, before the next marker.
 *
 * [onChanged] is called on the main thread; `important` is true when something the driver
 * would notice changed (speech started or stopped), false for routine location updates.
 */
class MarkerTracker(
    context: Context,
    private val onChanged: (important: Boolean) -> Unit,
) {
    private val appContext = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val announcer = Announcer(appContext) { main.post { onChanged(true) } }
    private var locationManager: LocationManager? = null
    private val listener = LocationListener { onLocation(it) }
    private var stopped = false
    private val settings = Settings(appContext)

    /** The county you're in, once a few GPS fixes agree; null until the first one. */
    var county: County? = null
        private set
    private var candidate: County? = null
    private var candidateFixes = 0
    /** A county line crossed while something else was being read; read when that finishes. */
    private var pendingCounty: County? = null
    private val countyReadAt = HashMap<Int, Long>()

    var lastLocation: Location? = null
        private set
    var nearby: List<NearbyMarker> = emptyList()
        private set
    val dataLoaded: Boolean get() = MarkerRepository.isLoaded
    val isSpeaking: Boolean get() = announcer.isSpeaking
    val speakingMarker: Marker? get() = announcer.speakingMarker
    val hasFix: Boolean get() = lastLocation != null
    val speakingTitle: String? get() = announcer.speakingMarker?.title
    val speakingLabel: String? get() = announcer.speakingMarker?.kindLabel
    var muted: Boolean
        get() = announcer.muted
        set(value) {
            announcer.muted = value
            if (value) announcer.stop()
            onChanged(true)
        }

    fun start() {
        Executors.newSingleThreadExecutor().execute {
            MarkerRepository.load(appContext)
            CountyRepository.load(appContext)
            main.post { if (!stopped) lastLocation?.let(::onLocation) ?: onChanged(true) }
        }
        startLocationIfAllowed()
    }

    fun stop() {
        stopped = true
        locationManager?.removeUpdates(listener)
        announcer.shutdown()
    }

    fun hasLocationPermission() =
        ContextCompat.checkSelfPermission(appContext, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    fun startLocationIfAllowed() {
        if (stopped || !hasLocationPermission() || locationManager != null) return
        val lm = appContext.getSystemService(LocationManager::class.java)
        locationManager = lm
        lm.getLastKnownLocation(LocationManager.GPS_PROVIDER)?.let(::onLocation)
        // Every 2 seconds or 10 meters, whichever is later.
        lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 2_000L, 10f, listener, Looper.getMainLooper())
    }

    fun readNow(item: NearbyMarker) {
        announcer.announce(item.marker)
    }

    fun stopReading() = announcer.stop()

    private fun onLocation(loc: Location) {
        if (stopped) return
        lastLocation = loc
        if (!MarkerRepository.isLoaded) return
        nearby = MarkerRepository.nearby(loc.latitude, loc.longitude, LIST_RADIUS_M)
        checkCounty(loc)
        maybeAnnounce(loc)
        onChanged(false)
    }

    /** Reads the nearest marker not yet read on this drive that's close and (when moving) ahead of you. */
    private fun maybeAnnounce(loc: Location) {
        if (announcer.muted) pendingCounty = null
        if (announcer.muted || announcer.isSpeaking) return
        pendingCounty?.let { c ->
            // Still there? (A long marker can outlast a short dip into a county.)
            if (c.fips != county?.fips) {
                pendingCounty = null
            } else if (announcer.announce(c.asMarker())) {
                pendingCounty = null
                countyReadAt[c.fips] = SystemClock.elapsedRealtime()
                return
            } else {
                return // speech isn't ready; try again on the next fix
            }
        }
        val speed = if (loc.hasSpeed()) loc.speed else 0f // meters per second
        val triggerM = when {
            speed > 20f -> 800.0 // highway (over ~45 mph): start early
            speed > 8f -> 500.0  // town driving
            else -> 250.0        // slow or parked
        }
        val heading = if (loc.hasBearing() && speed > 3f) loc.bearing.toDouble() else null
        val next = nearby.firstOrNull { n ->
            n.distanceM <= triggerM &&
                !announcer.alreadyHeard(n.marker) &&
                (heading == null || n.distanceM < 120 || Geo.angleBetween(heading, n.bearingDeg) <= 60)
        }
        if (next != null) announcer.announce(next.marker, where(next, heading))
    }

    /**
     * Notices when you've crossed into another county. Waits for [COUNTY_FIXES] fixes in a row
     * inside it, so a road running along a county line doesn't flip back and forth, and says
     * nothing for the county you start in or one read in the last [COUNTY_REPEAT_MS].
     */
    private fun checkCounty(loc: Location) {
        if (!CountyRepository.isLoaded) return
        if (loc.hasAccuracy() && loc.accuracy > 50f) return
        val here = CountyRepository.at(loc.latitude, loc.longitude) ?: return // outside Texas: keep the last one
        if (here.fips == county?.fips) { candidate = null; return }
        if (here.fips == candidate?.fips) candidateFixes++ else { candidate = here; candidateFixes = 1 }
        if (candidateFixes < COUNTY_FIXES) return
        val firstFix = county == null
        county = here
        candidate = null
        if (firstFix || !settings.announceCounties) return
        val readAt = countyReadAt[here.fips]
        if (readAt != null && SystemClock.elapsedRealtime() - readAt < COUNTY_REPEAT_MS) return
        pendingCounty = here
    }

    /** "on your right, about a quarter mile ahead", or "nearby" when we don't know which way you're going. */
    private fun where(n: NearbyMarker, heading: Double?): String {
        val distance = when {
            n.distanceM < 200 -> null
            n.distanceM < 550 -> "about a quarter mile"
            else -> "about half a mile"
        }
        if (heading == null) return if (distance == null) "nearby" else "$distance away"
        val rel = ((n.bearingDeg - heading + 540) % 360) - 180 // -180..180, negative = left
        val side = when {
            kotlin.math.abs(rel) <= 15 -> null
            rel > 0 -> "on your right"
            else -> "on your left"
        }
        return when {
            side == null && distance == null -> "just ahead"
            side == null -> "$distance ahead"
            distance == null -> side
            else -> "$side, $distance ahead"
        }
    }

    companion object {
        const val LIST_RADIUS_M = 25 * 1609.344 // list the closest markers within 25 miles
        private const val COUNTY_FIXES = 3 // about 6 seconds, or 30 meters, inside the new county
        private const val COUNTY_REPEAT_MS = 30 * 60 * 1000L // don't re-read a county within 30 minutes
    }
}
