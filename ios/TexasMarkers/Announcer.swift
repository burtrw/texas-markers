import AVFoundation

/// The few choices the app saves on the phone.
enum Settings {
    static let voiceKey = "voice_id"
    static let rateKey = "speech_rate"
    static let countiesKey = "announce_counties"

    /// The voice to read markers with; nil picks the best one automatically.
    static var voiceID: String? {
        let id = UserDefaults.standard.string(forKey: voiceKey)
        return id?.isEmpty == false ? id : nil
    }

    static var speechRate: Float {
        let r = UserDefaults.standard.float(forKey: rateKey)
        return r > 0 ? r : Voices.normalRate
    }

    /// Say "Now entering Travis County…" with a few facts when you cross a county line.
    static var announceCounties: Bool {
        UserDefaults.standard.object(forKey: countiesKey) as? Bool ?? true
    }
}

/// Picks and lists the voices the app can use: US English voices already on the phone.
enum Voices {
    static let normalRate: Float = 0.5 // iOS's own default speed
    static let speeds: [(label: String, rate: Float)] = [("Slower", 0.45), ("Normal", normalRate), ("Faster", 0.55)]

    static let sample = "Historical marker on your right, about a quarter mile ahead. " +
        "Bear County Courthouse. Built in eighteen ninety-six by Reverend John H Jones."

    /// Only the voices worth listening to for a whole inscription: any Enhanced or Premium voice
    /// you've downloaded, plus Samantha, the clearest of the built-in ones. Apple doesn't let apps
    /// ship or download its better voices; you add them in Settings.
    static func usable() -> [AVSpeechSynthesisVoice] {
        let english = AVSpeechSynthesisVoice.speechVoices()
            .filter { $0.language == "en-US" && !$0.voiceTraits.contains(.isNoveltyVoice) }
            .sorted { ($0.quality.rawValue, $1.name) > ($1.quality.rawValue, $0.name) }
        let good = english.filter { $0.quality != .default || $0.name.hasPrefix("Samantha") }
        return good.isEmpty ? english : good
    }

    /// The voice you chose, if it's still on the phone; otherwise the best one available:
    /// the highest quality installed, and Samantha (the clearest built-in voice) among equals.
    static func choose(_ preferred: String?) -> AVSpeechSynthesisVoice? {
        let voices = usable()
        if let chosen = voices.first(where: { $0.identifier == preferred }) { return chosen }
        guard let best = voices.first else { return nil }
        return voices.first { $0.quality == best.quality && $0.name.hasPrefix("Samantha") } ?? best
    }

    static func qualityLabel(_ v: AVSpeechSynthesisVoice) -> String {
        switch v.quality {
        case .premium: return "premium"
        case .enhanced: return "enhanced"
        default: return "standard"
        }
    }
}

/// Reads markers aloud with the iPhone's built-in, offline text-to-speech (free, no AI service).
/// Music ducks while it talks. Remembers what it has read only for this drive (so it doesn't
/// loop on a marker you're parked beside); nothing is saved.
@MainActor
final class Announcer: NSObject, AVSpeechSynthesizerDelegate {
    private let synth = AVSpeechSynthesizer()
    private var heard = Set<Int64>()
    /// The pieces of the marker being read; the marker is finished after `last`.
    private var current = Set<ObjectIdentifier>()
    private var last: ObjectIdentifier?

    private(set) var speakingMarker: Marker?
    var onStateChanged: () -> Void = {}

    override init() {
        super.init()
        synth.delegate = self
    }

    var isSpeaking: Bool { speakingMarker != nil }

    func alreadyHeard(_ marker: Marker) -> Bool { heard.contains(marker.atlasNumber) }

    /// A new drive starts fresh.
    func forgetHeard() { heard.removeAll() }

    /// Reads a marker aloud: where it is, its title, a short pause, then the inscription one
    /// sentence at a time (natural pauses, and Skip cuts in quickly). `place` is e.g.
    /// "on your right, about a quarter mile ahead".
    func announce(_ marker: Marker, where place: String? = nil) {
        let countyLine = marker.kind == "county"
        cancelSpeech()
        speakingMarker = marker
        // The tracker decides when to repeat county lines.
        if !countyLine { heard.insert(marker.atlasNumber) }

        let session = AVAudioSession.sharedInstance()
        try? session.setCategory(.playback, mode: .voicePrompt, options: [.duckOthers, .interruptSpokenAudioAndMixWithOthers])
        try? session.setActive(true)

        var parts: [AVSpeechUtterance] = []
        if countyLine {
            parts.append(utterance("Now entering \(Pronunciations.apply(marker.spokenTitle))."))
        } else {
            parts.append(utterance(place != nil ? "\(marker.kindLabel) \(place!)." : "\(marker.kindLabel)."))
            parts.append(utterance(Pronunciations.apply(marker.spokenTitle) + "."))
        }
        parts.last?.postUtteranceDelay = 0.6
        parts += Self.sentences(Pronunciations.apply(marker.speechText)).map(utterance)

        current = Set(parts.map { ObjectIdentifier($0) })
        last = parts.last.map { ObjectIdentifier($0) }
        parts.forEach(synth.speak)
        onStateChanged()
    }

    /// Plays the sample on the phone screen with the chosen voice and speed.
    func preview() {
        guard speakingMarker == nil else { return }
        cancelSpeech()
        try? AVAudioSession.sharedInstance().setCategory(.playback, mode: .voicePrompt, options: [.duckOthers])
        try? AVAudioSession.sharedInstance().setActive(true)
        synth.speak(utterance(Voices.sample))
    }

    func stop() {
        cancelSpeech()
        finished()
    }

    private func cancelSpeech() {
        current.removeAll() // so the old marker's "cancelled" callbacks are ignored
        last = nil
        if synth.isSpeaking { synth.stopSpeaking(at: .immediate) }
    }

    private func utterance(_ text: String) -> AVSpeechUtterance {
        let u = AVSpeechUtterance(string: text)
        u.voice = Voices.choose(Settings.voiceID)
        u.rate = Settings.speechRate
        return u
    }

    private func finished() {
        guard speakingMarker != nil else { return }
        speakingMarker = nil
        current.removeAll()
        last = nil
        try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
        onStateChanged()
    }

    // After . ! or ? (and an optional closing quote or bracket), before the next sentence's capital.
    private static let sentenceBreak = try! NSRegularExpression(pattern: "(?<=[.!?][\"')]?)\\s+(?=[\"(]?[A-Z0-9])")

    static func sentences(_ text: String) -> [String] {
        let ns = text as NSString
        var out: [String] = []
        var at = 0
        for m in sentenceBreak.matches(in: text, range: NSRange(location: 0, length: ns.length)) {
            out.append(ns.substring(with: NSRange(location: at, length: m.range.location - at)))
            at = m.range.location + m.range.length
        }
        out.append(ns.substring(from: at))
        return out.map { $0.trimmingCharacters(in: .whitespaces) }.filter { !$0.isEmpty }
    }

    // MARK: AVSpeechSynthesizerDelegate

    nonisolated func speechSynthesizer(_ synthesizer: AVSpeechSynthesizer, didFinish utterance: AVSpeechUtterance) {
        let id = ObjectIdentifier(utterance)
        Task { @MainActor in if id == self.last { self.finished() } }
    }

    nonisolated func speechSynthesizer(_ synthesizer: AVSpeechSynthesizer, didCancel utterance: AVSpeechUtterance) {
        let id = ObjectIdentifier(utterance)
        Task { @MainActor in if self.current.contains(id) { self.finished() } }
    }
}
