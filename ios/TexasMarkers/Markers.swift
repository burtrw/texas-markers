import Foundation

struct Marker: Identifiable, Equatable, Sendable {
    let atlasNumber: Int64
    let title: String
    let latitude: Double
    let longitude: Double
    let county: String
    let year: Int?
    let speechText: String
    /// The title as the voice says it; the screen shows `title`.
    let spokenTitle: String
    /// "marker", "courthouse", "historic_site", or "county" (a county line, see `County.asMarker`).
    let kind: String

    var id: Int64 { atlasNumber }

    /// What the voice calls it before the title.
    var kindLabel: String {
        switch kind {
        case "courthouse": return "County courthouse"
        case "historic_site": return "State historic site"
        case "county": return "County line"
        default: return "Historical marker"
        }
    }
}

struct NearbyMarker: Identifiable, Sendable {
    let marker: Marker
    let distanceM: Double
    let bearingDeg: Double
    var id: Int64 { marker.atlasNumber }
}

/// All announceable markers, loaded once from the bundled markers.tsv (built by `npm run data`).
/// Markers are bucketed into a grid of ~0.05° cells (about 5 km) so "what's near me"
/// only checks a handful of cells instead of all ~15,000 markers.
struct MarkerIndex: Sendable {
    private struct Cell: Hashable, Sendable {
        let row: Int32
        let col: Int32
        init(lat: Double, lon: Double) {
            row = Int32((lat / MarkerIndex.cellDeg).rounded(.down))
            col = Int32((lon / MarkerIndex.cellDeg).rounded(.down))
        }
        init(row: Int32, col: Int32) { self.row = row; self.col = col }
    }

    private static let cellDeg = 0.05
    private let grid: [Cell: [Marker]]
    let count: Int

    /// Takes a second or two; call off the main thread.
    static func load() -> MarkerIndex {
        var cells: [Cell: [Marker]] = [:]
        var n = 0
        for f in TSV.rows("markers") where f.count >= 7 {
            guard let id = Int64(f[0]), let lat = Double(f[2]), let lon = Double(f[3]) else { continue }
            let title = String(f[1])
            let spoken = f.count > 7 && !f[7].isEmpty ? String(f[7]) : title
            let kind = f.count > 8 && !f[8].isEmpty ? String(f[8]) : "marker"
            let m = Marker(
                atlasNumber: id, title: title, latitude: lat, longitude: lon, county: String(f[4]),
                year: Int(f[5]), speechText: String(f[6]), spokenTitle: spoken, kind: kind
            )
            cells[Cell(lat: lat, lon: lon), default: []].append(m)
            n += 1
        }
        return MarkerIndex(grid: cells, count: n)
    }

    /// Markers within `radiusM` meters of a point, closest first.
    func nearby(lat: Double, lon: Double, radiusM: Double) -> [NearbyMarker] {
        let span = Int32(radiusM / 5_000) + 1 // how many cells out to look
        let here = Cell(lat: lat, lon: lon)
        var out: [NearbyMarker] = []
        for r in (here.row - span)...(here.row + span) {
            for c in (here.col - span)...(here.col + span) {
                for m in grid[Cell(row: r, col: c)] ?? [] {
                    let d = Geo.distanceM(lat, lon, m.latitude, m.longitude)
                    if d <= radiusM {
                        out.append(NearbyMarker(marker: m, distanceM: d, bearingDeg: Geo.bearingDeg(lat, lon, m.latitude, m.longitude)))
                    }
                }
            }
        }
        return out.sorted { $0.distanceM < $1.distanceM }
    }
}

enum TSV {
    /// The rows of a bundled tab-separated file, without its header line.
    static func rows(_ name: String) -> [[Substring]] {
        guard let url = Bundle.main.url(forResource: name, withExtension: "tsv"),
              let text = try? String(contentsOf: url, encoding: .utf8) else { return [] }
        return text.split(separator: "\n").dropFirst().map { $0.split(separator: "\t", omittingEmptySubsequences: false) }
    }
}

enum Geo {
    private static let earthRadiusM = 6_371_000.0
    private static func rad(_ d: Double) -> Double { d * .pi / 180 }

    static func distanceM(_ lat1: Double, _ lon1: Double, _ lat2: Double, _ lon2: Double) -> Double {
        let dLat = rad(lat2 - lat1), dLon = rad(lon2 - lon1)
        let a = sin(dLat / 2) * sin(dLat / 2) + cos(rad(lat1)) * cos(rad(lat2)) * sin(dLon / 2) * sin(dLon / 2)
        return 2 * earthRadiusM * asin(sqrt(a))
    }

    /// Compass bearing from point 1 to point 2, 0–360°.
    static func bearingDeg(_ lat1: Double, _ lon1: Double, _ lat2: Double, _ lon2: Double) -> Double {
        let p1 = rad(lat1), p2 = rad(lat2), dLon = rad(lon2 - lon1)
        let y = sin(dLon) * cos(p2)
        let x = cos(p1) * sin(p2) - sin(p1) * cos(p2) * cos(dLon)
        return (atan2(y, x) * 180 / .pi + 360).truncatingRemainder(dividingBy: 360)
    }

    /// Smallest angle between two bearings, 0–180°.
    static func angleBetween(_ a: Double, _ b: Double) -> Double {
        let d = ((a - b).truncatingRemainder(dividingBy: 360) + 360).truncatingRemainder(dividingBy: 360)
        return d > 180 ? 360 - d : d
    }

    static func metersToMiles(_ m: Double) -> Double { m / 1609.344 }
}
