import AVFoundation
import SwiftUI

private let cream = Color(red: 0xF4 / 255, green: 0xEB / 255, blue: 0xD9 / 255)
private let navy = Color(red: 0x1F / 255, green: 0x3A / 255, blue: 0x5F / 255)
private let red = Color(red: 0xB2 / 255, green: 0x22 / 255, blue: 0x34 / 255)

/// The main screen: what's happening now, what's nearby, and one big Start/Stop button.
/// Voice and other choices live behind the gear.
struct ContentView: View {
    @EnvironmentObject private var tracker: MarkerTracker
    @State private var showSettings = false

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                header
                statusCard
                if tracker.running && !tracker.nearby.isEmpty { nearbyCard }
            }
            .padding(20)
        }
        .safeAreaInset(edge: .bottom) { driveButton }
        .foregroundStyle(navy)
        .background(cream.ignoresSafeArea())
        .sheet(isPresented: $showSettings) { SettingsView().environmentObject(tracker) }
        .preferredColorScheme(.light)
        .animation(.snappy, value: tracker.running)
        .animation(.snappy, value: tracker.speaking)
    }

    private var header: some View {
        HStack {
            Text("Texas Markers").font(.system(.largeTitle, design: .serif).bold())
            Spacer()
            Button { showSettings = true } label: {
                Image(systemName: "gearshape.fill")
                    .font(.title3)
                    .frame(width: 44, height: 44)
                    .background(.white.opacity(0.7), in: Circle())
            }
            .accessibilityLabel("Settings")
        }
    }

    // MARK: Status

    @ViewBuilder private var statusCard: some View {
        if tracker.locationDenied {
            card {
                status(icon: "location.slash.fill", eyebrow: "Location is off", title: "Turn it on to hear markers")
                Button("Open Settings") {
                    if let url = URL(string: UIApplication.openSettingsURLString) { UIApplication.shared.open(url) }
                }
                .buttonStyle(.borderedProminent)
                .tint(navy)
            }
        } else if let m = tracker.speaking {
            card {
                HStack(alignment: .top, spacing: 12) {
                    status(icon: "speaker.wave.2.fill", eyebrow: m.kind == "county" ? "Now entering" : m.kindLabel, title: m.title)
                    Spacer(minLength: 0)
                    Button { tracker.stopReading() } label: {
                        Image(systemName: "forward.fill")
                            .frame(width: 44, height: 44)
                            .background(cream, in: Circle())
                    }
                    .accessibilityLabel("Skip")
                }
            }
        } else if !tracker.running {
            card {
                status(
                    icon: "signpost.right.fill", eyebrow: "Ready",
                    title: tracker.markerCount.map { "\($0.formatted()) places to hear" } ?? "Loading…"
                )
            }
        } else if !tracker.hasFix {
            card { status(icon: "location.fill", eyebrow: "Listening", title: "Finding you…") }
        } else {
            card { status(icon: "ear.fill", eyebrow: "Listening", title: tracker.county?.name ?? "On the road") }
        }
    }

    private func status(icon: String, eyebrow: String, title: String) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            Label(eyebrow.uppercased(), systemImage: icon)
                .font(.caption.weight(.semibold))
                .kerning(0.8)
                .foregroundStyle(red)
            Text(title).font(.system(.title2, design: .serif).bold())
        }
    }

    private func card(@ViewBuilder _ content: () -> some View) -> some View {
        VStack(alignment: .leading, spacing: 16, content: content)
            .padding(20)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(.white.opacity(0.7), in: RoundedRectangle(cornerRadius: 24, style: .continuous))
    }

    // MARK: Nearby

    private var nearbyCard: some View {
        card {
            VStack(spacing: 0) {
                ForEach(Array(tracker.nearby.enumerated()), id: \.element.id) { index, item in
                    if index > 0 { Divider() }
                    Button { tracker.readNow(item) } label: {
                        HStack(spacing: 12) {
                            Image(systemName: icon(item.marker.kind))
                                .font(.footnote)
                                .foregroundStyle(red)
                                .frame(width: 20)
                            Text(item.marker.title).multilineTextAlignment(.leading)
                            Spacer(minLength: 8)
                            Text(miles(item.distanceM))
                                .font(.subheadline)
                                .monospacedDigit()
                                .foregroundStyle(navy.opacity(0.6))
                        }
                        .padding(.vertical, 12)
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                }
            }
            .padding(.vertical, -12)
        }
    }

    private func icon(_ kind: String) -> String {
        switch kind {
        case "courthouse": return "building.columns.fill"
        case "historic_site": return "star.fill"
        default: return "signpost.right.fill"
        }
    }

    private func miles(_ m: Double) -> String {
        let mi = Geo.metersToMiles(m)
        return mi < 0.1 ? "here" : String(format: mi < 10 ? "%.1f mi" : "%.0f mi", mi)
    }

    // MARK: Start / Stop

    private var driveButton: some View {
        Button {
            if tracker.running { tracker.stop() } else { tracker.start() }
        } label: {
            Label(tracker.running ? "Stop" : "Start", systemImage: tracker.running ? "stop.fill" : "play.fill")
                .font(.title3.bold())
                .foregroundStyle(.white)
                .frame(maxWidth: .infinity, minHeight: 60)
                .background(tracker.running ? red : navy, in: Capsule())
        }
        .disabled(tracker.locationDenied)
        .opacity(tracker.locationDenied ? 0.4 : 1)
        .padding(.horizontal, 20)
        .padding(.vertical, 12)
        .background(cream.opacity(0.95))
    }
}

/// Voice, speed and county lines. Tapping a voice or speed plays a sample.
private struct SettingsView: View {
    @EnvironmentObject private var tracker: MarkerTracker
    @Environment(\.dismiss) private var dismiss
    @AppStorage(Settings.voiceKey) private var voiceID = ""
    @AppStorage(Settings.rateKey) private var rate = Double(Voices.normalRate)
    @AppStorage(Settings.countiesKey) private var announceCounties = true
    @State private var voices = Voices.usable()

    var body: some View {
        NavigationStack {
            List {
                Section {
                    ForEach(voices, id: \.identifier) { v in
                        voiceRow(v.name, detail: v.quality == .default ? nil : Voices.qualityLabel(v).capitalized, id: v.identifier)
                    }
                } header: {
                    Text("Voice")
                } footer: {
                    Text("More voices: Settings → Accessibility → Read & Speak → Voices")
                }

                Section("Speed") {
                    Picker("Speed", selection: $rate) {
                        ForEach(Voices.speeds, id: \.label) { speed in
                            Text(speed.label).tag(Double(speed.rate))
                        }
                    }
                    .pickerStyle(.segmented)
                    .listRowBackground(Color.clear)
                    .listRowInsets(EdgeInsets())
                }

                Section {
                    Toggle("County lines", isOn: $announceCounties).tint(navy)
                } footer: {
                    Text("Data: Texas Historical Commission · Wikipedia (CC BY-SA)")
                        .multilineTextAlignment(.center)
                        .frame(maxWidth: .infinity)
                        .padding(.top, 24)
                }
            }
            .scrollContentBackground(.hidden)
            .background(cream.ignoresSafeArea())
            .foregroundStyle(navy)
            .navigationTitle("Settings")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("Done") { dismiss() }.tint(navy)
                }
            }
            .onChange(of: rate) { tracker.playSample() }
        }
        .preferredColorScheme(.light)
    }

    private func voiceRow(_ name: String, detail: String?, id: String) -> some View {
        Button {
            voiceID = id
            tracker.playSample()
        } label: {
            HStack {
                Text(name)
                if let detail {
                    Text(detail)
                        .font(.caption.weight(.semibold))
                        .padding(.horizontal, 8)
                        .padding(.vertical, 3)
                        .background(cream, in: Capsule())
                }
                Spacer()
                // Nothing chosen yet (or the chosen voice was deleted): the best one installed is in use.
                if Voices.choose(voiceID)?.identifier == id { Image(systemName: "checkmark").fontWeight(.semibold).foregroundStyle(red) }
            }
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }
}
