// Builds the data files both apps bundle, from the downloads in data/:
//   app-data/markers.tsv   markers, courthouses and state historic sites, with the words to read
//   app-data/counties.tsv  county lines and the words read when you cross one
// The phones carry these files, so the apps work with no signal and need no server.

import { mkdir, readFile, writeFile } from 'node:fs/promises';
import { toSpeech } from '../speech/speech.ts';

const OUT_DIR = 'app-data';
const NOT_ON_SITE = new Set(['Missing', 'In Storage']);
const tsv = (v) => String(v ?? '').replace(/[\t\r\n]+/g, ' ').trim();
const json = async (file, hint) => {
  try {
    return JSON.parse(await readFile(file, 'utf8'));
  } catch {
    console.error(`Missing ${file}. Run \`${hint}\` first.`);
    process.exit(1);
  }
};

const allMarkers = await json('data/markers.json', 'npm run data');
const allPlaces = await json('data/places.json', 'npm run data');
const allCounties = await json('data/counties.json', 'npm run data');

// County names, so "Travis Co." is read "Travis County" and "Lumber Co." "Lumber Company".
const counties = new Set(allMarkers.map((m) => m.county).filter(Boolean));

// Announceable: something standing at a known spot with text to read.
const announceable = allMarkers
  .filter((m) => m.latitude != null && m.inscription && !NOT_ON_SITE.has(m.condition))
  .map((m) => ({ ...m, speech: toSpeech(m.inscription, { counties }) }))
  .sort((a, b) => a.atlas_number - b.atlas_number);
// Placeholders like "marker pending" come out empty and are left out.
const rows = announceable.filter((m) => m.speech);

const places = allPlaces
  .map((p) => ({ ...p, speech: toSpeech(p.description, { counties }) }))
  .filter((p) => p.speech)
  .sort((a, b) => (a.id < b.id ? -1 : a.id > b.id ? 1 : 0));

// Courthouses that already have a courthouse marker within 250 m: read the building's
// description after that marker ("About the building: …") instead of announcing it twice.
const courthouseMarkers = announceable.filter((m) => /courthouse/i.test(m.title));
const exported = new Set(rows.map((m) => m.atlas_number));
const extraForMarker = new Map();
const merged = new Set();
for (const p of places) {
  if (p.kind !== 'courthouse') continue;
  let nearest = null;
  let nearestM = 250;
  for (const m of courthouseMarkers) {
    const d = distanceM(p.latitude, p.longitude, m.latitude, m.longitude);
    if (d <= nearestM) { nearest = m; nearestM = d; }
  }
  // One building per marker, and only markers the app actually has; the rest are read on their own.
  if (!nearest || !exported.has(nearest.atlas_number) || extraForMarker.has(nearest.atlas_number)) continue;
  extraForMarker.set(nearest.atlas_number, p.speech);
  merged.add(p.id);
}

const lines = ['atlas_number\ttitle\tlatitude\tlongitude\tcounty\tyear\tspeech_text\tspoken_title\tkind'];
for (const r of rows) {
  // The title as the voice should say it ("Rev." → "Reverend", "1936" → "nineteen thirty-six");
  // the screen still shows the original.
  const spokenTitle = toSpeech(r.title, { counties }) || r.title;
  const extra = extraForMarker.get(r.atlas_number);
  const speech = extra ? `${r.speech} About the building: ${extra}` : r.speech;
  lines.push([r.atlas_number, r.title, r.latitude, r.longitude, r.county, r.year_erected, speech, spokenTitle, 'marker'].map(tsv).join('\t'));
}
let placeCount = 0;
for (const p of places) {
  if (merged.has(p.id)) continue;
  // Places need a numeric ID like markers: courthouses use their Atlas number; historic
  // sites (no Atlas number) get 9000000000 + THC's site ID.
  const id = p.atlas_number ?? 9_000_000_000 + Number(p.id.split(':')[1]);
  const spokenTitle = toSpeech(p.title, { counties }) || p.title;
  lines.push([id, p.title, p.latitude, p.longitude, p.county, '', p.speech, spokenTitle, p.kind].map(tsv).join('\t'));
  placeCount++;
}
await mkdir(OUT_DIR, { recursive: true });
await writeFile(`${OUT_DIR}/markers.tsv`, lines.join('\n') + '\n');

// Counties: one line each with the words to read and the boundary as
// "lon lat,lon lat,…" rings, rings separated by "|" and polygons by ";".
const countyLines = ['fips\tname\tspoken_name\tspeech_text\tboundary'];
for (const c of allCounties) {
  const boundary = c.boundary.coordinates
    .map((rings) => rings.map((ring) => ring.map(([x, y]) => `${x} ${y}`).join(',')).join('|'))
    .join(';');
  countyLines.push([c.fips, c.name, toSpeech(c.name, { counties }) || c.name, toSpeech(c.description, { counties }), boundary].map(tsv).join('\t'));
}
await writeFile(`${OUT_DIR}/counties.tsv`, countyLines.join('\n') + '\n');

console.log(`Wrote ${allCounties.length} counties to ${OUT_DIR}/counties.tsv`);
console.log(`Wrote ${rows.length} markers (${extraForMarker.size} with courthouse details) and ${placeCount} places to ${OUT_DIR}/markers.tsv`);

function distanceM(lat1, lon1, lat2, lon2) {
  const rad = Math.PI / 180;
  const dLat = (lat2 - lat1) * rad, dLon = (lon2 - lon1) * rad;
  const a = Math.sin(dLat / 2) ** 2 + Math.cos(lat1 * rad) * Math.cos(lat2 * rad) * Math.sin(dLon / 2) ** 2;
  return 2 * 6_371_000 * Math.asin(Math.sqrt(a));
}
