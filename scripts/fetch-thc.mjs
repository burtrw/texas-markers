// Downloads the raw Texas Historical Commission (THC) marker data into data/raw/.
//
// Two sources, joined later on the 10-digit Atlas number:
//   1. Atlas "Raw Data" download (CSV): titles, inscriptions, county, condition, UTM coords.
//   2. THC's public ArcGIS layer (GeoJSON): WGS84 lat/lon for the markers it has mapped.
//
// Data: Texas Historical Commission, Texas Historic Sites Atlas. Credit THC when used.

import { mkdir, writeFile, readdir, rm } from 'node:fs/promises';
import { execFileSync } from 'node:child_process';
import path from 'node:path';

const RAW = path.resolve('data/raw');
const ATLAS = 'https://atlas.thc.texas.gov';
const GIS_LAYER =
  'https://services7.arcgis.com/2hv9bZMrcgZpr7i9/arcgis/rest/services/historical_marker/FeatureServer/0';
const MARKERS_COLLECTION = 104; // 104 = Historical Markers in the Atlas download form
const COUNTY_IDS = Array.from({ length: 254 }, (_, i) => String(i + 1)); // all 254 Texas counties

await mkdir(RAW, { recursive: true });

async function fetchAtlasCsv() {
  console.log('Downloading Atlas marker CSV (all 254 counties)…');
  const body = new URLSearchParams({
    counties: JSON.stringify(COUNTY_IDS),
    collections: JSON.stringify([MARKERS_COLLECTION]),
    fileType: 'CSV',
  });
  const res = await fetch(`${ATLAS}/Data/GetDataDownloadByCountyAndCollection`, { method: 'POST', body });
  if (!res.ok) throw new Error(`Atlas download failed: ${res.status} ${res.statusText}`);
  const zipPath = path.join(RAW, 'atlas-markers.zip');
  await writeFile(zipPath, Buffer.from(await res.arrayBuffer()));

  const outDir = path.join(RAW, 'atlas');
  await rm(outDir, { recursive: true, force: true });
  execFileSync('unzip', ['-q', '-o', zipPath, '-d', outDir]);
  const csv = (await readdir(outDir)).find((f) => f.endsWith('.csv'));
  if (!csv) throw new Error('No CSV found inside the Atlas zip');
  execFileSync('mv', [path.join(outDir, csv), path.join(RAW, 'atlas-markers.csv')]);
  await rm(outDir, { recursive: true, force: true });
  console.log('  saved data/raw/atlas-markers.csv');
}

async function fetchGisPoints() {
  console.log('Downloading mapped marker points from THC ArcGIS layer…');
  const features = [];
  const pageSize = 2000; // the layer's maxRecordCount
  for (let offset = 0; ; offset += pageSize) {
    const params = new URLSearchParams({
      where: '1=1',
      outFields: 'AtlasNum,MarkerNum,NAME,LATITUDE,LONGITUDE',
      outSR: '4326',
      orderByFields: 'OBJECTID',
      resultOffset: String(offset),
      resultRecordCount: String(pageSize),
      f: 'geojson',
    });
    const res = await fetch(`${GIS_LAYER}/query?${params}`);
    if (!res.ok) throw new Error(`GIS query failed: ${res.status}`);
    const page = await res.json();
    if (page.error) throw new Error(`GIS query error: ${JSON.stringify(page.error)}`);
    features.push(...page.features);
    process.stdout.write(`  ${features.length} points\r`);
    if (page.features.length < pageSize && !page.properties?.exceededTransferLimit) break;
  }
  await writeFile(
    path.join(RAW, 'gis-points.geojson'),
    JSON.stringify({ type: 'FeatureCollection', features }),
  );
  console.log(`\n  saved data/raw/gis-points.geojson (${features.length} points)`);
}

await fetchAtlasCsv();
await fetchGisPoints();
