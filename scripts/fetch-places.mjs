// Downloads THC county courthouses and state historic sites into data/places.json.
//
//   Courthouses: Atlas "Courthouse" download (collection 101) has the descriptions;
//                THC's county_courthouses map layer has the locations. Joined on Atlas number.
//   Historic sites: THC's historic_sites map layer has both.
//
// Data: Texas Historical Commission, Texas Historic Sites Atlas. Credit THC when used.

import { mkdir, mkdtemp, readdir, readFile, rm, writeFile } from 'node:fs/promises';
import { execFileSync } from 'node:child_process';
import os from 'node:os';
import path from 'node:path';
import { parse } from 'csv-parse/sync';

const ATLAS = 'https://atlas.thc.texas.gov';
const GIS = 'https://services7.arcgis.com/2hv9bZMrcgZpr7i9/arcgis/rest/services';
const COURTHOUSE_COLLECTION = 101;
const COUNTY_IDS = Array.from({ length: 254 }, (_, i) => String(i + 1));

const clean = (s) => String(s ?? '').replace(/\s+/g, ' ').trim();
const round6 = (n) => Math.round(n * 1e6) / 1e6; // about 10 cm
const sentence = (s) => (s && !/[.!?]$/.test(s) ? s + '.' : s);

async function gisFeatures(service, outFields) {
  const out = [];
  for (let offset = 0; ; offset += 1000) {
    const params = new URLSearchParams({
      where: '1=1', outFields, outSR: '4326', returnGeometry: 'true', f: 'json',
      resultOffset: String(offset), resultRecordCount: '1000',
    });
    const res = await fetch(`${GIS}/${service}/FeatureServer/0/query?${params}`);
    if (!res.ok) throw new Error(`${service}: ${res.status}`);
    const page = await res.json();
    out.push(...page.features);
    if (!page.exceededTransferLimit) return out;
  }
}

async function atlasCourthouses() {
  const body = new URLSearchParams({
    counties: JSON.stringify(COUNTY_IDS),
    collections: JSON.stringify([COURTHOUSE_COLLECTION]),
    fileType: 'CSV',
  });
  const res = await fetch(`${ATLAS}/Data/GetDataDownloadByCountyAndCollection`, { method: 'POST', body });
  if (!res.ok) throw new Error(`Atlas download failed: ${res.status}`);
  const dir = await mkdtemp(path.join(os.tmpdir(), 'thc-courthouses-'));
  try {
    const zip = path.join(dir, 'courthouses.zip');
    await writeFile(zip, Buffer.from(await res.arrayBuffer()));
    execFileSync('unzip', ['-q', '-o', zip, '-d', dir]);
    const csv = (await readdir(dir)).find((f) => f.endsWith('.csv'));
    if (!csv) throw new Error('No CSV in the Atlas courthouse download');
    return parse(await readFile(path.join(dir, csv), 'utf8'), { columns: true, bom: true, relax_quotes: true });
  } finally {
    await rm(dir, { recursive: true, force: true });
  }
}

/** "1930 C.H. Page & Brother/1958 Page Southerland Page" → "C.H. Page & Brother". */
function firstArchitect(s) {
  const a = clean(String(s ?? '').split('/')[0]).replace(/^\d{4}\s*[-–:]?\s*/, '');
  return a && !/^(unknown|n\/?a|none)$/i.test(a) ? a : '';
}

function courthouseText(row) {
  const year = clean(row.ConstructionDate).match(/\b(1[789]\d\d|20\d\d)\b/)?.[1];
  const description = sentence(clean(row.Description));
  // Many descriptions open with the style already ("Designed in a Classical Revival style…").
  const style = description.toLowerCase().includes(clean(row.Style).toLowerCase()) ? '' : clean(row.Style);
  const architect = firstArchitect(row.Architect);
  let intro = '';
  if (year || style || architect) {
    intro = 'Built' + (year ? ` in ${year}` : '') + (style ? ` in the ${style} style` : '') +
      (architect ? `, designed by ${architect}` : '') + '.';
  }
  return clean([intro, description].filter(Boolean).join(' '));
}

const atlasRows = await atlasCourthouses();
const byAtlas = new Map(atlasRows.map((r) => [clean(r.Atlas_Number), r]));
const courthousePoints = await gisFeatures('county_courthouses', 'Courthouse_Name,AtlasNum,Atlas_Number');
const sitePoints = await gisFeatures('historic_sites', 'Id,title,city,county,description,website');

const places = [];
for (const f of courthousePoints) {
  const atlas = clean(f.attributes.Atlas_Number ?? f.attributes.AtlasNum);
  const row = byAtlas.get(atlas);
  const { x, y } = f.geometry ?? {};
  if (!row || x == null || y == null) continue;
  const description = courthouseText(row);
  if (!description) continue;
  places.push({
    id: `courthouse:${atlas}`, kind: 'courthouse', atlas_number: atlas,
    // "Anderson County Courthouse (1914)" → "Anderson County Courthouse"; the year is in the text.
    title: clean(f.attributes.Courthouse_Name).replace(/\s*\(\d{4}\)\s*$/, '') || clean(row.Title),
    county: clean(row.County) || null, city: clean(row.City) || null,
    description, website: null, latitude: round6(y), longitude: round6(x),
  });
}
for (const f of sitePoints) {
  const a = f.attributes;
  const { x, y } = f.geometry ?? {};
  const description = clean(a.description);
  if (x == null || y == null || !description) continue;
  places.push({
    id: `site:${clean(a.Id)}`, kind: 'historic_site', atlas_number: null,
    title: clean(a.title), county: clean(a.county) || null, city: clean(a.city) || null,
    description, website: clean(a.website) || null, latitude: round6(y), longitude: round6(x),
  });
}

await mkdir('data', { recursive: true });
await writeFile('data/places.json', JSON.stringify(places));
const counts = places.reduce((m, p) => ((m[p.kind] = (m[p.kind] ?? 0) + 1), m), {});
console.log(`Wrote ${places.length} places to data/places.json:`, counts, `(Atlas had ${atlasRows.length} courthouse records, map had ${courthousePoints.length} courthouse points)`);
