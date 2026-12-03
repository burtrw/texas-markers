import Foundation

/// A Texas county: its name, the words read when you cross into it, and its boundary.
struct County: Equatable, Sendable {
    let fips: Int
    let name: String
    let spokenName: String
    let speechText: String
    /// Polygons; each is an outer ring then any holes, as flat [lon, lat, lon, lat, …] arrays.
    private let polygons: [[[Double]]]
    private let minLon: Double, maxLon: Double, minLat: Double, maxLat: Double

    init(fips: Int, name: String, spokenName: String, speechText: String, polygons: [[[Double]]]) {
        self.fips = fips
        self.name = name
        self.spokenName = spokenName
        self.speechText = speechText
        self.polygons = polygons
        var a = Double.greatestFiniteMagnitude, b = -Double.greatestFiniteMagnitude
        var c = Double.greatestFiniteMagnitude, d = -Double.greatestFiniteMagnitude
        for p in polygons {
            guard let ring = p.first else { continue }
            for i in stride(from: 0, to: ring.count - 1, by: 2) {
                a = min(a, ring[i]); b = max(b, ring[i]); c = min(c, ring[i + 1]); d = max(d, ring[i + 1])
            }
        }
        minLon = a; maxLon = b; minLat = c; maxLat = d
    }

    static func == (l: County, r: County) -> Bool { l.fips == r.fips }

    /// So the announcer can read a county line like a marker (IDs 8,000,000,000 + FIPS never clash).
    var asMarker: Marker {
        Marker(
            atlasNumber: 8_000_000_000 + Int64(fips), title: name, latitude: 0, longitude: 0,
            county: name.replacingOccurrences(of: " County", with: ""), year: nil, speechText: speechText,
            spokenTitle: spokenName, kind: "county"
        )
    }

    func contains(lat: Double, lon: Double) -> Bool {
        if lat < minLat || lat > maxLat || lon < minLon || lon > maxLon { return false }
        return polygons.contains { rings in
            guard let outer = rings.first, Self.inRing(outer, lat, lon) else { return false }
            return !rings.dropFirst().contains { Self.inRing($0, lat, lon) }
        }
    }

    /// Even-odd ray casting; ~100 m simplified boundaries are plenty for "which county am I in".
    private static func inRing(_ ring: [Double], _ lat: Double, _ lon: Double) -> Bool {
        guard ring.count >= 6 else { return false }
        var inside = false
        var j = ring.count - 2
        for i in stride(from: 0, to: ring.count - 1, by: 2) {
            let xi = ring[i], yi = ring[i + 1], xj = ring[j], yj = ring[j + 1]
            if (yi > lat) != (yj > lat) && lon < (xj - xi) * (lat - yi) / (yj - yi) + xi { inside.toggle() }
            j = i
        }
        return inside
    }
}

/// The 254 Texas counties, loaded once from the bundled counties.tsv (built by `npm run data`).
struct CountyIndex: Sendable {
    let counties: [County]

    /// Call off the main thread.
    static func load() -> CountyIndex {
        var list: [County] = []
        for f in TSV.rows("counties") where f.count >= 5 {
            guard let fips = Int(f[0]) else { continue }
            let polygons: [[[Double]]] = f[4].split(separator: ";").map { polygon in
                polygon.split(separator: "|").map { ring in
                    var flat: [Double] = []
                    for point in ring.split(separator: ",") {
                        let xy = point.split(separator: " ")
                        if xy.count == 2, let x = Double(xy[0]), let y = Double(xy[1]) { flat.append(x); flat.append(y) }
                    }
                    return flat
                }
            }
            let name = String(f[1])
            list.append(County(fips: fips, name: name, spokenName: f[2].isEmpty ? name : String(f[2]), speechText: String(f[3]), polygons: polygons))
        }
        return CountyIndex(counties: list)
    }

    /// The county containing a point, or nil outside Texas (or in a sliver between simplified lines).
    /// `hint` is checked first, since you're usually still in the county you were in.
    func at(lat: Double, lon: Double, hint: County?) -> County? {
        if let hint, hint.contains(lat: lat, lon: lon) { return hint }
        return counties.first { $0.contains(lat: lat, lon: lon) }
    }
}
