package com.ronnie.texasmarkers

import android.content.Context
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt

data class Marker(
    val atlasNumber: Long,
    val title: String,
    val latitude: Double,
    val longitude: Double,
    val county: String,
    val year: Int?,
    val speechText: String,
    /** The title as the voice says it; the screen shows [title]. */
    val spokenTitle: String = title,
    /** "marker", "courthouse", "historic_site", or "county" (a county line, see [County.asMarker]). */
    val kind: String = "marker",
) {
    /** What the voice calls it before the title. */
    val kindLabel: String
        get() = when (kind) {
            "courthouse" -> "County courthouse"
            "historic_site" -> "State historic site"
            "county" -> "County line"
            else -> "Historical marker"
        }
}

data class NearbyMarker(val marker: Marker, val distanceM: Double, val bearingDeg: Double)

/**
 * All announceable markers, loaded once from assets/markers.tsv (built by `npm run data`).
 * Markers are bucketed into a grid of ~0.05° cells (about 5 km) so "what's near me"
 * only checks a handful of cells instead of all ~15,000 markers.
 */
object MarkerRepository {
    private const val CELL_DEG = 0.05

    @Volatile private var grid: Map<Long, List<Marker>>? = null
    @Volatile var count: Int = 0
        private set

    /** Loads the markers if needed. Call from a background thread; takes about a second. */
    fun load(context: Context) {
        if (grid != null) return
        synchronized(this) {
            if (grid != null) return
            val cells = HashMap<Long, MutableList<Marker>>()
            var n = 0
            context.assets.open("markers.tsv").bufferedReader().useLines { lines ->
                lines.drop(1).forEach { line -> // first line is the header
                    val f = line.split('\t')
                    if (f.size < 7) return@forEach
                    val m = Marker(
                        atlasNumber = f[0].toLong(),
                        title = f[1],
                        latitude = f[2].toDouble(),
                        longitude = f[3].toDouble(),
                        county = f[4],
                        year = f[5].toIntOrNull(),
                        speechText = f[6],
                        spokenTitle = f.getOrNull(7)?.ifBlank { null } ?: f[1],
                        kind = f.getOrNull(8)?.ifBlank { null } ?: "marker",
                    )
                    cells.getOrPut(cellKey(m.latitude, m.longitude)) { mutableListOf() }.add(m)
                    n++
                }
            }
            count = n
            grid = cells
        }
    }

    val isLoaded: Boolean get() = grid != null

    /** Markers within [radiusM] meters of a point, closest first. */
    fun nearby(lat: Double, lon: Double, radiusM: Double): List<NearbyMarker> {
        val g = grid ?: return emptyList()
        val span = (radiusM / 5_000.0).toInt() + 1 // how many cells out to look
        val (row, col) = cell(lat, lon)
        val out = ArrayList<NearbyMarker>()
        for (r in row - span..row + span) for (c in col - span..col + span) {
            g[key(r, c)]?.forEach { m ->
                val d = Geo.distanceM(lat, lon, m.latitude, m.longitude)
                if (d <= radiusM) out.add(NearbyMarker(m, d, Geo.bearingDeg(lat, lon, m.latitude, m.longitude)))
            }
        }
        out.sortBy { it.distanceM }
        return out
    }

    private fun cell(lat: Double, lon: Double) =
        floor(lat / CELL_DEG).toInt() to floor(lon / CELL_DEG).toInt()

    private fun cellKey(lat: Double, lon: Double): Long = cell(lat, lon).let { key(it.first, it.second) }
    private fun key(row: Int, col: Int): Long = (row.toLong() shl 32) or (col.toLong() and 0xffffffffL)
}

object Geo {
    private const val EARTH_RADIUS_M = 6_371_000.0

    fun distanceM(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2) * sin(dLon / 2)
        return 2 * EARTH_RADIUS_M * asin(sqrt(a))
    }

    /** Compass bearing from point 1 to point 2, 0–360°. */
    fun bearingDeg(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val p1 = Math.toRadians(lat1)
        val p2 = Math.toRadians(lat2)
        val dLon = Math.toRadians(lon2 - lon1)
        val y = sin(dLon) * cos(p2)
        val x = cos(p1) * sin(p2) - sin(p1) * cos(p2) * cos(dLon)
        return (Math.toDegrees(atan2(y, x)) + 360) % 360
    }

    /** Smallest angle between two bearings, 0–180°. */
    fun angleBetween(a: Double, b: Double): Double {
        val d = ((a - b) % 360 + 360) % 360
        return if (d > 180) 360 - d else d
    }

    fun metersToMiles(m: Double) = m / 1609.344
}
