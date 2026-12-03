package com.ronnie.texasmarkers

import android.content.Context

/** A Texas county: its name, the words read when you cross into it, and its boundary. */
class County(
    val fips: Int,
    val name: String,
    val spokenName: String,
    val speechText: String,
    /** Polygons; each is an outer ring then any holes, as flat [lon, lat, lon, lat, …] arrays. */
    private val polygons: List<List<DoubleArray>>,
) {
    private val minLon: Double
    private val maxLon: Double
    private val minLat: Double
    private val maxLat: Double

    init {
        var a = Double.MAX_VALUE; var b = -Double.MAX_VALUE; var c = Double.MAX_VALUE; var d = -Double.MAX_VALUE
        for (p in polygons) {
            val ring = p.first()
            for (i in ring.indices step 2) {
                a = minOf(a, ring[i]); b = maxOf(b, ring[i]); c = minOf(c, ring[i + 1]); d = maxOf(d, ring[i + 1])
            }
        }
        minLon = a; maxLon = b; minLat = c; maxLat = d
    }

    /** So the announcer can read a county line like a marker (IDs 8,000,000,000 + FIPS never clash). */
    fun asMarker() = Marker(
        atlasNumber = 8_000_000_000L + fips, title = name, latitude = 0.0, longitude = 0.0,
        county = name.removeSuffix(" County"), year = null, speechText = speechText,
        spokenTitle = spokenName, kind = "county",
    )

    fun contains(lat: Double, lon: Double): Boolean {
        if (lat < minLat || lat > maxLat || lon < minLon || lon > maxLon) return false
        return polygons.any { rings -> inRing(rings[0], lat, lon) && rings.drop(1).none { inRing(it, lat, lon) } }
    }

    /** Even-odd ray casting; ~100 m simplified boundaries are plenty for "which county am I in". */
    private fun inRing(ring: DoubleArray, lat: Double, lon: Double): Boolean {
        var inside = false
        var j = ring.size - 2
        for (i in ring.indices step 2) {
            val xi = ring[i]; val yi = ring[i + 1]; val xj = ring[j]; val yj = ring[j + 1]
            if ((yi > lat) != (yj > lat) && lon < (xj - xi) * (lat - yi) / (yj - yi) + xi) inside = !inside
            j = i
        }
        return inside
    }
}

/** The 254 Texas counties, loaded once from assets/counties.tsv (built by `npm run data`). */
object CountyRepository {
    @Volatile private var counties: List<County>? = null
    /** The last county found; checked first, since you're usually still in it. */
    @Volatile private var last: County? = null

    /** Call from a background thread. */
    fun load(context: Context) {
        if (counties != null) return
        synchronized(this) {
            if (counties != null) return
            val list = ArrayList<County>(254)
            context.assets.open("counties.tsv").bufferedReader().useLines { lines ->
                lines.drop(1).forEach { line ->
                    val f = line.split('\t')
                    if (f.size < 5) return@forEach
                    val polygons = f[4].split(';').map { polygon ->
                        polygon.split('|').map { ring ->
                            val points = ring.split(',')
                            DoubleArray(points.size * 2).also { arr ->
                                points.forEachIndexed { i, pt ->
                                    val space = pt.indexOf(' ')
                                    arr[i * 2] = pt.substring(0, space).toDouble()
                                    arr[i * 2 + 1] = pt.substring(space + 1).toDouble()
                                }
                            }
                        }
                    }
                    list.add(County(f[0].toInt(), f[1], f[2].ifBlank { f[1] }, f[3], polygons))
                }
            }
            counties = list
        }
    }

    val isLoaded: Boolean get() = counties != null

    /** The county containing a point, or null outside Texas (or in a sliver between simplified lines). */
    fun at(lat: Double, lon: Double): County? {
        last?.let { if (it.contains(lat, lon)) return it }
        val found = counties?.firstOrNull { it.contains(lat, lon) }
        if (found != null) last = found
        return found
    }
}
