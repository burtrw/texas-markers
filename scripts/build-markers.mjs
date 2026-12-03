// Joins the raw THC files into one clean list: data/markers.json
//
// Location priority:
//   1. THC's mapped GIS point (lat/lon)                  → location_source = 'thc_gis'
//   2. Otherwise, the CSV's UTM coordinates, converted    → location_source = 'thc_utm'
//   3. Otherwise no location (kept, but never announced)  → location_source = null
// Any point outside a Texas bounding box is discarded as bad data.

import { readFile, writeFile } from 'node:fs/promises';
import { parse } from 'csv-parse/sync';

const TEXAS = { minLat: 25.8, maxLat: 36.6, minLon: -106.7, maxLon: -93.5 };
// Markers in these conditions aren't standing where you'd drive past them.
const NOT_ON_SITE = new Set(['Missing', 'In Storage']);

const csvText = await readFile('data/raw/atlas-markers.csv', 'utf8');
const rows = parse(csvText, { columns: true, bom: true, relax_quotes: true });
const gis = JSON.parse(await readFile('data/raw/gis-points.geojson', 'utf8'));

const pointsByAtlas = new Map();
for (const f of gis.features) {
  const atlas = String(f.properties.AtlasNum ?? '').trim();
  const [lon, lat] = f.geometry?.coordinates ?? [];
  if (atlas && inTexas(lat, lon)) pointsByAtlas.set(atlas, { lat, lon });
}

const clean = (v) => {
  const s = (v ?? '').replace(/\s+/g, ' ').trim();
  return s === '' ? null : s;
};
const bool = (v) => (v === 'True' ? true : v === 'False' ? false : null);
const int = (v) => (/^\d+$/.test((v ?? '').trim()) ? Number(v.trim()) : null);

const stats = { total: 0, thc_gis: 0, thc_utm: 0, none: 0, rejectedOutOfTexas: 0, announceable: 0 };
const markers = [];

for (const r of rows) {
  const atlas_number = clean(r.Atlas_Number);
  if (!atlas_number) continue;
  stats.total++;

  let loc = pointsByAtlas.get(atlas_number);
  let location_source = loc ? 'thc_gis' : null;
  if (!loc) {
    const zone = int(r.Utm_Zone), east = Number(r.Utm_East), north = Number(r.Utm_North);
    if (zone && east > 0 && north > 0) {
      const p = utmToLatLon(zone, east, north);
      if (inTexas(p.lat, p.lon)) {
        loc = p;
        location_source = 'thc_utm';
      } else stats.rejectedOutOfTexas++;
    }
  }
  stats[location_source ?? 'none']++;

  const inscription = clean(r.MarkerText);
  const condition = clean(r.ConditionText);
  const m = {
    atlas_number: Number(atlas_number),
    marker_number: int(r.MarkerNum),
    title: clean(r.Title),
    index_name: clean(r.IndexName),
    inscription,
    year_erected: int(r.Year),
    county: clean(r.County),
    county_id: int(r.CountyId),
    city: clean(r.City),
    address: clean(r.Address),
    location_description: clean(r.Loc_Desc),
    subjects: clean(r.Code)?.split(';').map((s) => s.trim()).filter(Boolean) ?? [],
    marker_type: clean(r.Size),
    condition,
    is_rthl: bool(r.Rthl), // Recorded Texas Historic Landmark
    is_private_property: bool(r.PrivateProperty),
    has_images: bool(r.HasImages),
    latitude: loc ? round6(loc.lat) : null,
    longitude: loc ? round6(loc.lon) : null,
    location_source,
  };
  if (m.latitude != null && m.inscription && !NOT_ON_SITE.has(condition)) stats.announceable++;
  markers.push(m);
}

await writeFile('data/markers.json', JSON.stringify(markers));
console.log('Wrote data/markers.json');
console.table(stats);

// ---------- helpers ----------

function inTexas(lat, lon) {
  return (
    Number.isFinite(lat) && Number.isFinite(lon) &&
    lat >= TEXAS.minLat && lat <= TEXAS.maxLat && lon >= TEXAS.minLon && lon <= TEXAS.maxLon
  );
}

function round6(n) {
  return Math.round(n * 1e6) / 1e6;
}

// UTM (northern hemisphere, NAD83 ≈ WGS84 at this precision) → lat/lon in degrees.
function utmToLatLon(zone, easting, northing) {
  const a = 6378137, f = 1 / 298.257223563, k0 = 0.9996;
  const e2 = f * (2 - f), ep2 = e2 / (1 - e2);
  const x = easting - 500000, y = northing;
  const M = y / k0;
  const mu = M / (a * (1 - e2 / 4 - (3 * e2 ** 2) / 64 - (5 * e2 ** 3) / 256));
  const e1 = (1 - Math.sqrt(1 - e2)) / (1 + Math.sqrt(1 - e2));
  const phi1 =
    mu + (3 * e1 / 2 - 27 * e1 ** 3 / 32) * Math.sin(2 * mu) +
    (21 * e1 ** 2 / 16 - 55 * e1 ** 4 / 32) * Math.sin(4 * mu) +
    (151 * e1 ** 3 / 96) * Math.sin(6 * mu) + (1097 * e1 ** 4 / 512) * Math.sin(8 * mu);
  const sin1 = Math.sin(phi1), cos1 = Math.cos(phi1), tan1 = Math.tan(phi1);
  const N1 = a / Math.sqrt(1 - e2 * sin1 ** 2);
  const T1 = tan1 ** 2, C1 = ep2 * cos1 ** 2;
  const R1 = (a * (1 - e2)) / (1 - e2 * sin1 ** 2) ** 1.5;
  const D = x / (N1 * k0);
  const lat =
    phi1 - (N1 * tan1 / R1) * (D ** 2 / 2 -
      (5 + 3 * T1 + 10 * C1 - 4 * C1 ** 2 - 9 * ep2) * D ** 4 / 24 +
      (61 + 90 * T1 + 298 * C1 + 45 * T1 ** 2 - 252 * ep2 - 3 * C1 ** 2) * D ** 6 / 720);
  const lon0 = ((zone - 1) * 6 - 180 + 3) * Math.PI / 180;
  const lon =
    lon0 + (D - (1 + 2 * T1 + C1) * D ** 3 / 6 +
      (5 - 2 * C1 + 28 * T1 - 3 * C1 ** 2 + 8 * ep2 + 24 * T1 ** 2) * D ** 5 / 120) / cos1;
  return { lat: lat * 180 / Math.PI, lon: lon * 180 / Math.PI };
}
