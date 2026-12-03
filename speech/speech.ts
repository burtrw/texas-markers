// Rewrites a marker inscription so a phone's text-to-speech voice reads it naturally.
// Plain rules, no AI: deterministic, free, and easy to test (see speech.test.ts).
// Used by scripts/build-app-data.mjs when it writes the apps' data files.

/** Bump this whenever the rules change. */
export const SPEECH_VERSION = 6;

export interface SpeechOptions {
  /** Texas county names, so "Travis Co." becomes "Travis County" and "Lumber Co." becomes "Lumber Company". */
  counties?: Set<string>;
}

const MONTHS: Record<string, string> = {
  Jan: 'January', Feb: 'February', Mar: 'March', Apr: 'April', Aug: 'August',
  Sept: 'September', Sep: 'September', Oct: 'October', Nov: 'November', Dec: 'December',
};

// Titles that come before a name: "Rev. John Smith" → "Reverend John Smith".
const TITLES: Record<string, string> = {
  Rev: 'Reverend', Dr: 'Doctor', Gen: 'General', Col: 'Colonel', Capt: 'Captain',
  Lt: 'Lieutenant', Sgt: 'Sergeant', Maj: 'Major', Gov: 'Governor', Pvt: 'Private',
  Cpl: 'Corporal', Hon: 'Honorable', Sen: 'Senator', Mt: 'Mount', Ft: 'Fort',
  Msgr: 'Monsignor', Adm: 'Admiral', Supt: 'Superintendent', Prof: 'Professor', Rt: 'Right',
};

// Capitalized words that usually start a sentence. A single letter followed by one of these
// ("Company A. The…") is the end of a sentence, not an initial.
const SENTENCE_STARTERS = new Set(
  ('The This That These Those In On At He She It They His Her Its Their A An After Before When While During ' +
    'By From Later Many Most Some Today Now With As Although Though Built Born Here There Also Following ' +
    'Members Over Under Until Since Because Its We Our One Two Three Several Each Both Such Following Then ' +
    'Soon In However Among Throughout Through For Of To Upon Despite Originally Construction Services')
    .split(' '),
);

const ONES = ['zero', 'one', 'two', 'three', 'four', 'five', 'six', 'seven', 'eight', 'nine', 'ten', 'eleven',
  'twelve', 'thirteen', 'fourteen', 'fifteen', 'sixteen', 'seventeen', 'eighteen', 'nineteen'];
const TENS = ['', '', 'twenty', 'thirty', 'forty', 'fifty', 'sixty', 'seventy', 'eighty', 'ninety'];
const TENS_PLURAL = ['', '', 'twenties', 'thirties', 'forties', 'fifties', 'sixties', 'seventies', 'eighties', 'nineties'];

function twoDigits(n: number): string {
  if (n < 20) return ONES[n];
  return TENS[Math.floor(n / 10)] + (n % 10 ? '-' + ONES[n % 10] : '');
}

/** 1936 → "nineteen thirty-six", 1900 → "nineteen hundred", 1905 → "nineteen oh five", 2008 → "two thousand eight". */
export function yearWords(year: number): string {
  const hi = Math.floor(year / 100);
  const lo = year % 100;
  if (year >= 2000 && year < 2010) return lo ? `two thousand ${ONES[lo]}` : 'two thousand';
  if (lo === 0) return `${twoDigits(hi)} hundred`;
  if (lo < 10) return `${twoDigits(hi)} oh ${ONES[lo]}`;
  return `${twoDigits(hi)} ${twoDigits(lo)}`;
}

/** 1930 → "nineteen thirties", 1800 → "eighteen hundreds", 2000 → "two thousands". */
function decadeWords(year: number): string {
  const hi = Math.floor(year / 100);
  const lo = year % 100;
  if (year === 2000) return 'two thousands';
  if (lo === 0) return `${twoDigits(hi)} hundreds`;
  if (lo === 10) return `${twoDigits(hi)} tens`;
  return `${twoDigits(hi)} ${TENS_PLURAL[lo / 10]}`;
}

// A 4-digit number right after one of these words is an ID, not a year ("Farm to Market Road 1826").
const NOT_YEAR_BEFORE = /(?:Road|Highway|Interstate|Loop|Spur|Route|Number|number|Box|Lot|Block|Suite|Room|Section|Survey|Abstract|Lodge|Chapter|Post|Volume|Vol\.|page|Camp|Unit|Station|Engine|Locomotive|Car|Grant|Patent|Certificate|Tract|Plat|Ordinance|Bill|Act|Resolution|Bulletin|Mile|Order|Code|Zip|\$)\s*$/;
// A 4-digit number right after one of these is always a year ("in 1921", "March 6, 1893").
const YEAR_BEFORE = /(?:\b(?:in|by|since|until|till|from|to|through|of|during|about|around|before|after|born|died|early|late|mid|spring|summer|fall|autumn|winter|year|January|February|March|April|May|June|July|August|September|October|November|December)|\d,)\s*$/i;
// …or right before one of these ("1500 acres").
const NOT_YEAR_AFTER = /^\s*(?:acres?|feet|foot|ft|miles?|yards?|meters?|people|persons|members|students|pupils|residents|inhabitants|men|women|soldiers|troops|volunteers|families|dollars|head|bales|cattle|horses|votes|voters|copies|pounds|tons|gallons|bushels|square|sq|seats?|graves|burials|names|signatures|books|volumes|ballots|employees|workers|children|veterans|marchers|Texans|delegates)\b/i;

// Words that come after something and may also end a sentence: "John Smith Jr. He…".
const SUFFIXES: Record<string, string> = {
  Jr: 'Junior', Sr: 'Senior', Bros: 'Brothers', Inc: 'Incorporated', Ave: 'Avenue',
  Blvd: 'Boulevard', Hwy: 'Highway',
};

// Old-style first names on 1800s records: "Wm. Smith" → "William Smith".
const FIRST_NAMES: Record<string, string> = {
  Wm: 'William', Geo: 'George', Jas: 'James', Chas: 'Charles', Thos: 'Thomas', Jno: 'John',
  Benj: 'Benjamin', Edw: 'Edward', Jos: 'Joseph', Robt: 'Robert', Saml: 'Samuel', Danl: 'Daniel',
  Eliz: 'Elizabeth', Margt: 'Margaret', Nathl: 'Nathaniel', Richd: 'Richard', Wmson: 'Williamson',
};

// State and country abbreviations: "born in Tenn. in 1820" → "born in Tennessee in 1820".
const PLACES: Record<string, string> = {
  Tex: 'Texas', Tenn: 'Tennessee', La: 'Louisiana', Miss: 'Mississippi', Ark: 'Arkansas', Ala: 'Alabama',
  Ky: 'Kentucky', Ga: 'Georgia', Va: 'Virginia', Mo: 'Missouri', Ill: 'Illinois', Ind: 'Indiana',
  Pa: 'Pennsylvania', Md: 'Maryland', Okla: 'Oklahoma', Kans: 'Kansas', Kan: 'Kansas', Nebr: 'Nebraska',
  Colo: 'Colorado', Ariz: 'Arizona', Calif: 'California', Wis: 'Wisconsin', Mich: 'Michigan',
  Conn: 'Connecticut', Mass: 'Massachusetts', Fla: 'Florida', Mex: 'Mexico',
};
const PLACE_INITIALS: Record<string, string> = {
  'N.C.': 'North Carolina', 'S.C.': 'South Carolina', 'N.Y.': 'New York', 'N.M.': 'New Mexico',
  'N.J.': 'New Jersey', 'D.C.': 'D C',
};

// Other abbreviations read as words.
const WORDS: Record<string, string> = {
  Bro: 'Brother', Dept: 'Department', Corp: 'Corporation', Assn: 'Association', Univ: 'University',
  Messrs: 'Messers', approx: 'approximately', est: 'established', Est: 'Established', Jul: 'July',
  Ry: 'Railway', Natl: 'National', Intl: 'International', Mfg: 'Manufacturing', Co_op: 'Co-op',
};

const DIRECTIONS: Record<string, string> = {
  N: 'north', S: 'south', E: 'east', W: 'west', NE: 'northeast', NW: 'northwest', SE: 'southeast', SW: 'southwest',
};

/** Placeholder "inscriptions" like "--", "marker pending" or "RTHL medallion only". */
const PLACEHOLDER = /^[\s\-–—.()[\]]*(n\/a|no text|marker pending|(rthl|htc|texas cemetery|historic texas cemetery)?\s*medallion( only)?|[\-–—\s]+)?[\s\-–—.()[\]]*$/i;

/**
 * Returns text ready for text-to-speech, or "" when there's nothing worth reading
 * (the app skips those markers).
 */
export function toSpeech(inscription: string | null | undefined, opts: SpeechOptions = {}): string {
  if (!inscription) return '';
  let t = inscription.normalize('NFC').replace(/\s+/g, ' ').trim();
  if (isPlaceholder(t)) return '';

  // Typography.
  t = t.replace(/[‘’]/g, "'").replace(/[“”]/g, '"').replace(/…/g, '...');

  // Editor's notes in brackets, e.g. "[See school district names on back]".
  t = t.replace(/\s*\[[^\]]*\]\s*/g, ' ');

  // A bare marker year at the very end, e.g. "… for all. (2016)", isn't worth reading.
  t = t.replace(/\s*\(\d{4}\)\s*$/, '');

  // Year ranges: "1861-65" → "1861 to 1865", "(1870–1943)" → "(1870 to 1943)".
  t = t.replace(/\b(1[5-9]\d\d|20\d\d)\s?[-–—]\s?(\d{4}|\d{2})\b(?!\s?(?:feet|ft|acres|miles|mi)\b)/g, (_, a: string, b: string) => {
    let end = b.length === 2 ? Number(a.slice(0, 2) + b) : Number(b);
    if (end < Number(a)) end += 100; // "1899-01" → 1901
    return `${a} to ${end}`;
  });

  // Born / died / about: "(b. 1820" → "(born 1820", "d. Jan. 1896" → "died Jan. 1896", "ca. 1878" → "about 1878".
  const dateAhead = String.raw`(?=\s?(?:\d|(?:Jan|Feb|Mar|Apr|May|June?|July?|Aug|Sept?|Oct|Nov|Dec)[a-z]*\b))`;
  t = t.replace(new RegExp(String.raw`(^|[\s(,;])b\.` + dateAhead, 'g'), '$1born');
  t = t.replace(new RegExp(String.raw`(^|[\s(,;])d\.` + dateAhead, 'g'), '$1died');
  t = t.replace(/(^|[\s(,;])(?:ca|c|circa)\.?\s?(?=\d{4})/gi, '$1about ');

  // Confederate / U.S. abbreviations.
  t = withSentenceEnd(t, /\bC\.\s?S\.\s?A\.?(?=\W|$)/g, 'Confederate States Army');
  t = t.replace(/\bC\.\s?S\.(?=\s)/g, 'Confederate States');
  t = t.replace(/\bU\.\s?S\.\s?A\.?(?=\W|$)/g, 'U.S.A.');
  t = t.replace(/\bU\.\s?S\.(?=\W|$)/g, 'U.S.');

  // Texas roads: "FM 1457" → "Farm to Market Road 1457", "I-35" → "Interstate 35".
  t = t.replace(/\bF\.?\s?M\.?\s?(\d+)/g, 'Farm to Market Road $1');
  t = t.replace(/\bR\.?\s?M\.?\s?(\d+)/g, 'Ranch to Market Road $1');
  t = t.replace(/\bS\.?H\.?\s(\d+)/g, 'State Highway $1');
  t = t.replace(/\bU\.?S\.?\s(?:Hwy\.?\s|Highway\s)?(\d+)/g, 'U.S. Highway $1');
  t = t.replace(/\b(?:I\.?H\.?\s?|I-\s?|Interstate\s)(\d+)/g, 'Interstate $1');

  // "St." before a name is Saint ("St. John's"); otherwise Street ("Church St. in 1882").
  t = t.replace(/\bSt\.(\s+)(?=[A-Z])/g, 'Saint$1');
  t = withSentenceEnd(t, /\bSt\./g, 'Street');

  // "Co.": County after a county name ("Travis Co."), otherwise Company ("Lumber Co.").
  t = t.replace(/\b([A-Z][a-z]+(?:\s[A-Z][a-z]+)?)\sCo\.(\s+[A-Z]|[\s,;:)]|$)/g, (_, before: string, after: string) => {
    const last = before.split(' ');
    const isCounty = opts.counties?.has(before) || opts.counties?.has(last[last.length - 1]);
    const word = isCounty ? 'County' : 'Company';
    return `${before} ${word}${/^\s+[A-Z]/.test(after) ? '.' : ''}${after}`;
  });
  t = withSentenceEnd(t, /\bCo\./g, 'Company');

  for (const [abbr, word] of Object.entries(TITLES)) {
    t = t.replace(new RegExp(String.raw`\b${abbr}\.(?=\s)`, 'g'), word);
  }
  for (const [abbr, word] of Object.entries(SUFFIXES)) {
    t = withSentenceEnd(t, new RegExp(String.raw`\b${abbr}\.`, 'g'), word);
  }
  for (const [abbr, word] of Object.entries(MONTHS)) {
    t = withSentenceEnd(t, new RegExp(String.raw`\b${abbr}\.`, 'g'), word);
  }

  // Old-style first names, states, and other abbreviations (rules v6).
  for (const [abbr, word] of Object.entries(FIRST_NAMES)) {
    t = t.replace(new RegExp(String.raw`\b${abbr}\.\s?(?=[A-Z]|and\b|&)`, 'g'), word + ' ');
  }
  for (const [abbr, word] of Object.entries(PLACE_INITIALS)) {
    t = withSentenceEnd(t, new RegExp(String.raw`\b${abbr.slice(0, -1).replace(/\./g, String.raw`\.\s?`)}\.`, 'g'), word);
  }
  for (const [abbr, word] of Object.entries(PLACES)) {
    // Only after a word or comma ("born in Tenn.", "Memphis, Tenn."), so "Miss Smith" is untouched.
    t = withSentenceEnd(t, new RegExp(String.raw`(?<=[a-z,]\s)${abbr}\.`, 'g'), word);
  }
  for (const [abbr, word] of Object.entries(WORDS)) {
    t = withSentenceEnd(t, new RegExp(String.raw`\b${abbr}\.`, 'g'), word);
  }
  t = t.replace(/\bsq\.\s?(ft|feet|mi|miles)\b\.?/g, (_, u: string) => (u.startsWith('f') ? 'square feet' : 'square miles'));

  // Numbers: "No. 798" / "#1" → "Number 798" / "number 1".
  t = t.replace(/\bNo\.\s?(?=\d)/g, 'Number ');
  t = t.replace(/#\s?(?=\d)/g, 'number ');

  // Distances: "4 mi. N" → "4 miles north", "30 ft." → "30 feet".
  t = t.replace(/\b(\d[\d,.]*)\s?(mi|ft|yds?)\b\.?(?:\s(N|S|E|W|NE|NW|SE|SW)\b\.?)?/g, (_, n: string, unit: string, dir?: string) => {
    const units: Record<string, string> = { mi: n === '1' ? 'mile' : 'miles', ft: n === '1' ? 'foot' : 'feet', yd: 'yards', yds: 'yards' };
    return `${n} ${units[unit]}${dir ? ' ' + DIRECTIONS[dir] : ''}`;
  });

  // Date ranges: "(December 16, 1813 - March 6, 1893)" → "… 1813 to March 6, 1893)",
  // and day ranges: "December 5-6, 1835" → "December 5 to 6, 1835".
  const MONTH_NAMES = 'January|February|March|April|May|June|July|August|September|October|November|December';
  t = t.replace(new RegExp(String.raw`(\d{4})\s*[-–—]+\s*(?=(?:${MONTH_NAMES})\b)`, 'g'), '$1 to ');
  t = t.replace(new RegExp(String.raw`\b(${MONTH_NAMES})\s(\d{1,2})\s?[-–]\s?(\d{1,2})\b`, 'g'), '$1 $2 to $3');

  // Titles written without a space: "Rev.J.W. Thomas" → "Reverend J.W. Thomas".
  for (const [abbr, word] of Object.entries(TITLES)) {
    t = t.replace(new RegExp(String.raw`\b${abbr}\.(?=[A-Z])`, 'g'), word + ' ');
  }

  // Masonic lodges: "A.F. & A.M." → "A F and A M".
  t = withSentenceEnd(t, /\bA\.\s?F\.\s?(?:&|and)\s?A\.\s?M\./g, 'A F and A M');

  // Initials: "John H. Jones" → "John H Jones", "W.P. Allen" → "W P Allen", so the voice doesn't
  // stop as if each period ended a sentence. "U.S." stays (the voice says it well), and "I." is
  // left alone ("World War I. The…"), as is a letter before a sentence starter ("Company A. The…").
  t = t.replace(/(?<![A-Za-z])([A-HJ-Z])\.\s?(?=([A-Z]\.|[A-Z][a-z']*))/g, (m, letter: string, next: string, offset: number, all: string) => {
    if (letter === 'U' && all.startsWith('S.', offset + 2)) return m; // U.S.
    if (letter === 'S' && all.slice(Math.max(0, offset - 2), offset) === 'U.') return m;
    if (SENTENCE_STARTERS.has(next)) return m;
    return letter + ' ';
  });

  // A last initial before a lowercase word: "M. E. and Estela Garcia" → "M E and Estela Garcia".
  t = t.replace(/\b([A-HJ-Z]) ([A-HJ-Z])\.(?=\s[a-z])/g, '$1 $2');
  // …and a middle initial before "and": "James E. and Fannie Ferguson" → "James E and Fannie Ferguson".
  t = t.replace(/\b([A-Z][a-z]+ [A-HJ-Z])\.(?= and\b)/g, '$1');

  // Years in words: "1936" → "nineteen thirty-six", "1930s" → "nineteen thirties".
  t = t.replace(/(?<![\d,.$])\b(1[5-9]\d\d|20\d\d)(s|'s)?\b(?![\d,]\d)/g, (m, digits: string, plural: string | undefined, offset: number, all: string) => {
    const year = Number(digits);
    if (plural) return year % 10 === 0 ? decadeWords(year) : m;
    const before = all.slice(Math.max(0, offset - 14), offset);
    if (YEAR_BEFORE.test(before)) return yearWords(year); // "In 1921 workers…" is still a year
    if (NOT_YEAR_BEFORE.test(before)) return m;
    if (NOT_YEAR_AFTER.test(all.slice(offset + m.length, offset + m.length + 16))) return m;
    return yearWords(year);
  });

  // Pause before a designation tacked onto the end: "…about 1877 Historic Texas Cemetery".
  t = t.replace(/([^\s.,;:!?])\s+(Recorded Texas Historic Landmark|Historic Texas Cemetery)\b/g, '$1. $2');

  // Symbols and dashes.
  t = t.replace(/\s?&\s?/g, ' and ');
  t = t.replace(/([A-Za-z])\/([A-Za-z])/g, '$1 and $2');
  t = t.replace(/\s+[-–—]+\s+|\s?[–—]+\s?|\s--+\s?/g, ', ');

  // Tidy spacing and punctuation left behind.
  t = t
    .replace(/\s+([,.;:!?)])/g, '$1')
    .replace(/\(\s+/g, '(')
    .replace(/,\s*,+/g, ',')
    .replace(/,\s*\./g, '.')
    .replace(/\.\s*\.(?!\.)/g, '.')
    .replace(/\s{2,}/g, ' ')
    .replace(/^[,;:\s]+|[,;:\s]+$/g, '')
    .trim();
  return t;
}

export function isPlaceholder(text: string): boolean {
  return text.length < 80 && PLACEHOLDER.test(text);
}

/**
 * Replaces an abbreviation whose period might also be the end of a sentence. If a capitalized
 * word follows ("Smith Jr. He was…"), keep a period so the voice still pauses.
 */
function withSentenceEnd(text: string, pattern: RegExp, word: string): string {
  return text.replace(new RegExp(pattern.source + String.raw`(\s+[A-Z])?`, pattern.flags), (_m, next?: string) =>
    next ? `${word}.${next}` : word,
  );
}
