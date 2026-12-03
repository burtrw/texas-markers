// Downloads Texas's 254 counties into data/counties.json, for county-line announcements:
//   Boundaries: THC's TexasCounties map layer, simplified to about 100 m (plenty for "which county am I in").
//   Facts:      Wikipedia's "List of counties in Texas" table (county seat, established, formed from, named for).
// Joined on FIPS code.
//
// Credit: Texas Historical Commission (boundaries); Wikipedia contributors, CC BY-SA (facts).

import { mkdir, writeFile } from 'node:fs/promises';

const GIS = 'https://services7.arcgis.com/2hv9bZMrcgZpr7i9/arcgis/rest/services/TexasCounties/FeatureServer/0/query';
const WIKI = 'https://en.wikipedia.org/w/api.php';
const UA = { 'User-Agent': 'texas-markers-app/1.0 (offline historical marker reader)' };

const unescape = (s) => s
  .replace(/&#(\d+);/g, (_, n) => String.fromCodePoint(Number(n)))
  .replace(/&#x([0-9a-f]+);/gi, (_, n) => String.fromCodePoint(parseInt(n, 16)))
  .replace(/&nbsp;/g, ' ').replace(/&quot;/g, '"').replace(/&#39;/g, "'")
  .replace(/&lt;/g, '<').replace(/&gt;/g, '>').replace(/&amp;/g, '&');
const cellText = (s) => unescape(s.replace(/<sup.*?<\/sup>/gs, '').replace(/<[^>]+>/g, '')).replace(/\s+/g, ' ').trim();

async function wikipediaFacts() {
  const params = new URLSearchParams({ action: 'parse', page: 'List of counties in Texas', prop: 'text', format: 'json' });
  const res = await fetch(`${WIKI}?${params}`, { headers: UA });
  if (!res.ok) throw new Error(`Wikipedia: ${res.status}`);
  const html = (await res.json()).parse.text['*'];
  const table = html.match(/<table.*?<\/table>/gs).find((t) => t.includes('Etymology'));
  if (!table) throw new Error('County table not found on Wikipedia page');
  const facts = new Map();
  for (const row of table.match(/<tr.*?<\/tr>/gs).slice(1)) {
    const cells = [...row.matchAll(/<t[hd][^>]*>(.*?)<\/t[hd]>/gs)].map((m) => cellText(m[1]));
    const [name, fips, seat, est, origin, etymology] = cells;
    if (!/^\d{3}$/.test(fips ?? '')) continue;
    facts.set(48000 + Number(fips), { name, seat, est, origin, etymology });
  }
  return facts;
}

async function boundaries() {
  const params = new URLSearchParams({
    where: '1=1', outFields: 'CNTY_NM,FIPS', outSR: '4326', f: 'geojson',
    maxAllowableOffset: '0.001', geometryPrecision: '5', resultRecordCount: '2000',
  });
  const res = await fetch(`${GIS}?${params}`);
  if (!res.ok) throw new Error(`THC counties: ${res.status}`);
  return (await res.json()).features;
}

/** "March 24, 1846" → "1846-03-24". */
function isoDate(s) {
  const d = new Date(`${s} UTC`);
  return Number.isNaN(d.getTime()) ? null : d.toISOString().slice(0, 10);
}

/**
 * The words read after "Now entering Anderson County.":
 * "The county seat is Palestine. Established in 1846 from Houston County. Named for Kenneth
 *  Lewis Anderson, the last vice president of the Republic of Texas."
 */
function countyText({ name, seat, est, origin, etymology }) {
  const parts = [];
  // Counties whose seat shares the name ("Andrews County … Andrews") still say it; it's useful.
  if (seat) parts.push(`The county seat is ${seat}.`);
  const year = est?.match(/\d{4}/)?.[0];
  if (/original 23/i.test(origin ?? '')) {
    parts.push(`One of the original 23 counties of the Republic of Texas${year ? `, dating to ${year}` : ''}.`);
  } else if (year) {
    parts.push(`Established in ${year}${origin ? ` from ${origin}` : ''}.`);
  }
  let named = (etymology ?? '')
    .replace(/\s*\((?:c\.\s*)?\d{4}\s*[–-]\s*\d{4}\)/g, '') // life dates
    .replace(/\s*\((disputed|Spanish:[^)]*)\)/gi, '')
    .replace(/(\.?)\s*\(([^)]*)\)/g, (_, period, inner) =>
      // "(Frío is Spanish for "cold")" or ". (spelling differs…)" → its own sentence;
      // "(and first native-born)" or "(no relation)" → set off with commas.
      period || /^[A-Z]/.test(inner) ? `. ${inner[0].toUpperCase()}${inner.slice(1)}.` : `, ${inner},`)
    .replace(/,\s*([.;,]|$)/g, '$1')
    .replace(/\.\s*\./g, '.')
    .replace(/\s+/g, ' ')
    .trim();
  if (named) {
    if (/^disputed:\s*/i.test(named)) {
      named = named.replace(/^disputed:\s*either\s*/i, '').replace(/^disputed:\s*/i, '');
      parts.push(`Its name is disputed: either ${named}`);
    } else {
      // "The Comal River" → "Named for the Comal River"; "Its county seat" → "Named for its county seat".
      named = named.replace(/^(The|An|A|Its|Their|Neighboring)\b/, (w) => w.toLowerCase());
      parts.push(`Named for ${named}`);
    }
    if (!/[.!?]["”']?$/.test(parts.at(-1))) parts[parts.length - 1] += '.';
  }
  return parts.join(' ');
}

const facts = await wikipediaFacts();
const features = await boundaries();
const counties = [];
const missing = [];
for (const f of features) {
  const fips = Number(f.properties.FIPS);
  const fact = facts.get(fips);
  const name = fact?.name || `${f.properties.CNTY_NM} County`;
  if (!fact) missing.push(name);
  const geometry = f.geometry.type === 'Polygon'
    ? { type: 'MultiPolygon', coordinates: [f.geometry.coordinates] }
    : f.geometry;
  counties.push({
    fips, name,
    seat: fact?.seat || null,
    established: fact ? isoDate(fact.est) : null,
    formed_from: fact?.origin || null,
    named_for: fact?.etymology || null,
    description: fact ? countyText(fact) : '',
    boundary: geometry,
  });
}

counties.sort((a, b) => a.fips - b.fips);
await mkdir('data', { recursive: true });
await writeFile('data/counties.json', JSON.stringify(counties));
console.log(`Wrote ${counties.length} counties to data/counties.json (${facts.size} with Wikipedia facts).`);
if (missing.length) console.log('No Wikipedia facts for:', missing.join(', '));
