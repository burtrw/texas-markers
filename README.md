# Texas Historical Markers

<p align="center">
  <img src="docs/screenshot-android.png" width="320" alt="Texas Markers on Android: listening in Williamson County, with a list of nearby historical markers and how far away each one is">
</p>

Texas has more than 17,000 roadside historical markers, and at 75 miles an hour you can read exactly none of them. This free app reads them to you instead.

Start it when you get in the car and it tells you the stories as you pass them: the cattle trails, the courthouse fights, the towns the railroad skipped, the dance hall that's somehow still open. It works on Android and iPhone, and it keeps working in the long stretches with no signal, which y'all know is most of West Texas.

Read more about why I built it in the [announcement post](https://ronnieburt.com/texas-historical-markers-app/).

- **Free, with no account.** Nothing to sign up for.
- **Works offline.** Every marker is already on your phone.
- **Private.** Your location never leaves the phone, and nothing about your drives is saved.
- **More than markers.** County courthouses, state historic sites, and a few facts each time you cross a county line.

## Get the app

- **Android:** download `texas-markers.apk` from the [latest release](https://github.com/burtrw/texas-markers/releases/latest) on your phone and open it. Android will ask you to allow installs from your browser the first time. It needs Android 10 or newer.
- **iPhone:** Apple doesn't allow installing apps from GitHub, so for now you build it yourself with Xcode (see [iOS app](#ios-app-ios) below).

The rest of this page is for building the apps yourself.

Marker data: **Texas Historical Commission**, [Texas Historic Sites Atlas](https://atlas.thc.texas.gov). THC allows non-commercial use with credit. County facts: Wikipedia, "List of counties in Texas" (CC BY-SA).

## How the data flows

```
THC Atlas CSV (text) ─┐
THC ArcGIS (lat/lon) ─┼─ npm run fetch ─► data/ ─ npm run build ─► app-data/markers.tsv  ─► bundled into
Wikipedia (counties) ─┘                                             app-data/counties.tsv    both apps
```

## Setup

```bash
npm install
npm run data   # fetch + build: downloads everything and writes app-data/
```

Re-run `npm run data` any time to pick up THC updates, then rebuild the apps. `data/` and `app-data/` are generated and not committed.

## What's in the data files

- `markers.tsv`: every marker with a location and inscription that isn't missing or in storage (about 15,000 of 17,400), then THC's county courthouses and state historic sites. Each has the text to read, rewritten for text-to-speech by the rules in `speech/speech.ts` ("Rev." → "Reverend", "John H. Jones" → "John H Jones" so initials don't sound like sentence ends, "1936" → "nineteen thirty-six", "1861-65" → "eighteen sixty-one to eighteen sixty-five", "FM 1457" → "Farm to Market Road 1457"; road and lodge numbers stay digits). Placeholders like "marker pending" are left out. `npm test` runs the rules' tests.
- A courthouse that already has a courthouse marker within 250 m is read as part of that marker ("About the building: …"); the rest are announced as "County courthouse …" or "State historic site …".
- `counties.tsv`: the 254 county boundaries (simplified to about 100 m) and what's read when you cross into one ("Now entering Travis County. The county seat is Austin…").

## Locations

1. THC's mapped GIS point (about 16,100 markers).
2. Otherwise THC's UTM coordinates, converted (78 more).
3. Otherwise no location; kept, but never announced (about 1,100).

## What both apps do

They follow GPS and read the nearest marker ahead of you with the phone's built-in text-to-speech (music ducks while it talks). They say where it is ("on your right, about a quarter mile ahead"), the title, a short pause, then the inscription a sentence at a time. Texas names the voice gets wrong (Bexar, Refugio, Nacogdoches…) are respelled only for speaking (`Pronunciations.kt` / `Pronunciations.swift`). A marker is read once per drive, so sitting beside one doesn't repeat it; the next drive starts fresh.

## Android app (`android/`)

An Android Auto app (Car App Library, POI category). Open **Texas Markers** on the car screen; it lists the closest markers within 25 miles and reads them as you pass. Pick the voice and speed under **4. Voice** on the phone screen. Everything stops when you leave the app or disconnect.

```bash
npm run data
cd android && ./gradlew installDebug   # phone connected over USB with USB debugging on
```

The app is signed with a permanent key kept outside the repo (`~/.android/texas-markers/release.jks` + `keystore.properties`). Back both up; without them an update won't install over the old version.

### Phone-only drive mode (cars without Android Auto on the phone, e.g. a Volvo with Google built-in)

Open Texas Markers on the phone, grant the permissions it lists (location set to **Allow all the time**, Bluetooth, notifications), and check your cars among your paired Bluetooth devices (one or more). When the phone connects to any of them, a background service starts, reads markers through the car's Bluetooth audio, and shows an ongoing notification with **Skip** and **Turn off**. It stops when the car disconnects. If Android won't start it in the background, it posts a "Tap to start" notification instead. Opening the app on an Android Auto screen takes over from drive mode.

On the phone, Android Auto must allow sideloaded apps: Android Auto settings → tap **Version** 10 times → ⋮ → **Developer settings** → turn on **Unknown sources**.

## iOS app (`ios/`)

A SwiftUI app. Tap **Start drive mode** and it reads markers through whatever the phone's sound is connected to (CarPlay, Bluetooth, or the speaker), and keeps going with the phone locked or another app in front. The screen lists the closest markers (tap one to hear it now), has **Skip**, and lets you pick the voice and speed. For a more natural voice, download an Enhanced or Premium one in Settings → Accessibility → Read & Speak → Voices → English.

```bash
npm run data
open ios/TexasMarkers.xcodeproj   # pick your iPhone, set your Team under Signing & Capabilities, then Run
```

- **No CarPlay screen.** Apple only approves CarPlay apps in set categories; this plays as ordinary audio instead.
- **Starting it from the car.** iOS doesn't let an app start itself when the car connects. In the Shortcuts app, make an automation ("When CarPlay connects" or "When Bluetooth connects to your car") that runs **Start Texas Markers**.
- **Installing.** With a free Apple account the app stops opening after 7 days until you run it from Xcode again; a paid developer account ($99/year) removes that and allows TestFlight.

## License

The code is free software under the [GNU General Public License v3.0](LICENSE).

The marker, courthouse and historic-site text and locations belong to the Texas Historical Commission, which allows non-commercial use with credit; that data isn't covered by the GPL, so don't sell anything built from it. County facts come from Wikipedia under CC BY-SA.
