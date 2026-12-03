import CoreLocation
import Foundation

/// The heart of the app: follows GPS, keeps the list of nearby markers, and decides which one
/// to read aloud. Crossing a county line reads "Now entering … County" and a few facts, before
/// the next marker. Keeps going with the phone locked or another app in front.
@MainActor
final class MarkerTracker: NSObject, ObservableObject, CLLocationManagerDelegate {
    static let shared = MarkerTracker()

    static let listRadiusM = 25 * 1609.344 // list the closest markers within 25 miles
    private static let listSize = 20
    private static let countyFixes = 3 // a few seconds, or 30 meters, inside the new county
    private static let countyRepeat: TimeInterval = 30 * 60 // don't re-read a county within 30 minutes

    @Published private(set) var running = false
    @Published private(set) var nearby: [NearbyMarker] = []
    /// The county you're in, once a few GPS fixes agree; nil until the first one.
    @Published private(set) var county: County?
    @Published private(set) var speaking: Marker?
    @Published private(set) var markerCount: Int?
    @Published private(set) var authorization: CLAuthorizationStatus
    @Published private(set) var hasFix = false

    private let manager = CLLocationManager()
    private let announcer = Announcer()
    private var markers: MarkerIndex?
    private var counties: CountyIndex?
    private var lastLocation: CLLocation?
    private var wantsStart = false

    private var candidate: County?
    private var candidateFixes = 0
    /// A county line crossed while something else was being read; read when that finishes.
    private var pendingCounty: County?
    private var countyReadAt: [Int: Date] = [:]

    private override init() {
        authorization = manager.authorizationStatus
        super.init()
        manager.delegate = self
        manager.desiredAccuracy = kCLLocationAccuracyBestForNavigation
        manager.distanceFilter = 10
        manager.activityType = .automotiveNavigation
        manager.pausesLocationUpdatesAutomatically = false
        announcer.onStateChanged = { [weak self] in self?.speaking = self?.announcer.speakingMarker }
        Task.detached(priority: .userInitiated) {
            let m = MarkerIndex.load()
            let c = CountyIndex.load()
            await MainActor.run {
                self.markers = m
                self.counties = c
                self.markerCount = m.count
                if let loc = self.lastLocation { self.onLocation(loc) }
            }
        }
    }

    var locationDenied: Bool { authorization == .denied || authorization == .restricted }

    func start() {
        guard !running else { return }
        switch authorization {
        case .notDetermined:
            wantsStart = true
            manager.requestWhenInUseAuthorization()
        case .authorizedWhenInUse, .authorizedAlways:
            begin()
        default:
            break // the screen explains how to turn location back on
        }
    }

    private func begin() {
        wantsStart = false
        running = true
        // Each drive starts fresh: nothing about earlier drives is kept.
        announcer.forgetHeard()
        county = nil
        candidate = nil
        pendingCounty = nil
        countyReadAt.removeAll()
        manager.allowsBackgroundLocationUpdates = true
        manager.showsBackgroundLocationIndicator = true
        manager.startUpdatingLocation()
    }

    func stop() {
        wantsStart = false
        guard running else { return }
        running = false
        manager.stopUpdatingLocation()
        manager.allowsBackgroundLocationUpdates = false
        announcer.stop()
        nearby = []
        hasFix = false
        lastLocation = nil
    }

    func readNow(_ item: NearbyMarker) { announcer.announce(item.marker) }
    func stopReading() { announcer.stop() }
    func playSample() { announcer.preview() }

    private func onLocation(_ loc: CLLocation) {
        guard running else { return }
        lastLocation = loc
        hasFix = true
        guard let markers else { return }
        let all = markers.nearby(lat: loc.coordinate.latitude, lon: loc.coordinate.longitude, radiusM: Self.listRadiusM)
        nearby = Array(all.prefix(Self.listSize))
        checkCounty(loc)
        maybeAnnounce(loc, all)
    }

    /// Reads the nearest marker not yet read on this drive that's close and (when moving) ahead of you.
    private func maybeAnnounce(_ loc: CLLocation, _ all: [NearbyMarker]) {
        if announcer.isSpeaking { return }
        if let c = pendingCounty {
            pendingCounty = nil
            // Still there? (A long marker can outlast a short dip into a county.)
            if c.fips == county?.fips {
                announcer.announce(c.asMarker)
                countyReadAt[c.fips] = Date()
                return
            }
        }
        let speed = max(loc.speed, 0) // meters per second; negative means unknown
        let triggerM: Double
        if speed > 20 { triggerM = 800 }     // highway (over ~45 mph): start early
        else if speed > 8 { triggerM = 500 } // town driving
        else { triggerM = 250 }              // slow or parked
        let heading: Double? = loc.course >= 0 && speed > 3 ? loc.course : nil
        let next = all.first { n in
            n.distanceM <= triggerM &&
                !announcer.alreadyHeard(n.marker) &&
                (heading == nil || n.distanceM < 120 || Geo.angleBetween(heading!, n.bearingDeg) <= 60)
        }
        if let next { announcer.announce(next.marker, where: Self.place(next, heading)) }
    }

    /// Notices when you've crossed into another county. Waits for a few fixes in a row inside it,
    /// so a road running along a county line doesn't flip back and forth, and says nothing for
    /// the county you start in or one read in the last half hour.
    private func checkCounty(_ loc: CLLocation) {
        guard let counties else { return }
        if loc.horizontalAccuracy < 0 || loc.horizontalAccuracy > 50 { return }
        // Outside Texas: keep the last one.
        guard let here = counties.at(lat: loc.coordinate.latitude, lon: loc.coordinate.longitude, hint: county) else { return }
        if here.fips == county?.fips { candidate = nil; return }
        if here.fips == candidate?.fips { candidateFixes += 1 } else { candidate = here; candidateFixes = 1 }
        if candidateFixes < Self.countyFixes { return }
        let firstFix = county == nil
        county = here
        candidate = nil
        if firstFix || !Settings.announceCounties { return }
        if let readAt = countyReadAt[here.fips], Date().timeIntervalSince(readAt) < Self.countyRepeat { return }
        pendingCounty = here
    }

    /// "on your right, about a quarter mile ahead", or "nearby" when we don't know which way you're going.
    static func place(_ n: NearbyMarker, _ heading: Double?) -> String {
        let distance: String?
        if n.distanceM < 200 { distance = nil }
        else if n.distanceM < 550 { distance = "about a quarter mile" }
        else { distance = "about half a mile" }
        guard let heading else { return distance == nil ? "nearby" : "\(distance!) away" }
        let rel = (n.bearingDeg - heading + 540).truncatingRemainder(dividingBy: 360) - 180 // -180..180, negative = left
        let side: String? = abs(rel) <= 15 ? nil : (rel > 0 ? "on your right" : "on your left")
        switch (side, distance) {
        case (nil, nil): return "just ahead"
        case (nil, let d?): return "\(d) ahead"
        case (let s?, nil): return s
        case (let s?, let d?): return "\(s), \(d) ahead"
        }
    }

    // MARK: CLLocationManagerDelegate (called on the main thread, where the manager was made)

    nonisolated func locationManager(_ manager: CLLocationManager, didUpdateLocations locations: [CLLocation]) {
        guard let loc = locations.last else { return }
        MainActor.assumeIsolated { self.onLocation(loc) }
    }

    nonisolated func locationManagerDidChangeAuthorization(_ manager: CLLocationManager) {
        let status = manager.authorizationStatus
        MainActor.assumeIsolated {
            self.authorization = status
            let allowed = status == .authorizedWhenInUse || status == .authorizedAlways
            if allowed && self.wantsStart { self.begin() }
            if !allowed && self.running { self.stop() }
        }
    }

    nonisolated func locationManager(_ manager: CLLocationManager, didFailWithError error: Error) {}
}
