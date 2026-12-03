// Run with: npm test   (Node runs TypeScript directly)
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { toSpeech } from './speech.ts';

const counties = new Set(['Travis', 'Fannin', 'Fort Bend', 'Llano']);
const say = (s: string) => toSpeech(s, { counties });

test('year ranges', () => {
  assert.equal(say('Rabb Jr. (1870-1943), one of'), 'Rabb Junior (eighteen seventy to nineteen forty-three), one of');
  assert.equal(say('Served 1861-65 in the war.'), 'Served eighteen sixty-one to eighteen sixty-five in the war.');
  assert.equal(say('torn down in 1968-69.'), 'torn down in nineteen sixty-eight to nineteen sixty-nine.');
  assert.equal(say('from 1899-01.'), 'from eighteen ninety-nine to nineteen oh one.');
});

test('born, died, about', () => {
  assert.equal(say('Sarah Skelton (d. 1920), and'), 'Sarah Skelton (died nineteen twenty), and');
  assert.equal(say('(b. Virginia, 1786 - d. Texas, 1848)'), '(b. Virginia, seventeen eighty-six, d. Texas, eighteen forty-eight)');
  assert.equal(say('Carl (d. January 1896), B'), 'Carl (died January eighteen ninety-six), B');
  assert.equal(say('Established ca. 1878 here.'), 'Established about eighteen seventy-eight here.');
  assert.equal(say('FROM THE c. 1854 HOME'), 'FROM THE about eighteen fifty-four HOME');
});

test('titles and Saint/Street', () => {
  assert.equal(say('Rev. John Smith and Dr. Owen G. Jones'), 'Reverend John Smith and Doctor Owen G Jones');
  assert.equal(say("Gen. Sam Houston met Capt. Jack Hays."), 'General Sam Houston met Captain Jack Hays.');
  assert.equal(say("Since 1970, St. John's/St. Paul's program"), "Since nineteen seventy, Saint John's and Saint Paul's program");
  assert.equal(say('at Fulton and Church St. in 1882.'), 'at Fulton and Church Street in eighteen eighty-two.');
  assert.equal(say('near Ft. Worth and Mt. Bonnell'), 'near Fort Worth and Mount Bonnell');
});

test('sentence-ending abbreviations keep a pause', () => {
  assert.equal(say('built by John Smith Jr. He later'), 'built by John Smith Junior. He later');
  assert.equal(say('Henger & Chambers Co. The three-story'), 'Henger and Chambers Company. The three-story');
});

test('County vs Company', () => {
  assert.equal(say('moved to Travis Co. in 1850'), 'moved to Travis County in eighteen fifty');
  assert.equal(say('Railway Co., founded by'), 'Railway Company, founded by');
  assert.equal(say('B. Blankenship & Co., General'), 'B Blankenship and Company, General');
});

test('Confederate and U.S.', () => {
  assert.equal(say('as Lt. Colonel, C.S.A. Made commanding'), 'as Lieutenant Colonel, Confederate States Army. Made commanding');
  assert.equal(say('John H. Reagan, C.S.A. Postmaster-General, U. S. Congressman'),
    'John H Reagan, Confederate States Army. Postmaster-General, U.S. Congressman');
});

test('roads, numbers, distances', () => {
  assert.equal(say('Cemetery on FM 1457. Site 33 miles west on US 90.'),
    'Cemetery on Farm to Market Road 1457. Site 33 miles west on U.S. Highway 90.');
  assert.equal(say('along I-35 and IH 10'), 'along Interstate 35 and Interstate 10');
  assert.equal(say('Masonic Lodge No. 798 and Engine #1 ran.'), 'Masonic Lodge Number 798 and Engine number 1 ran.');
  assert.equal(say('from Eldridge (4 mi. N), renaming'), 'from Eldridge (4 miles north), renaming');
});

test('dates', () => {
  assert.equal(say('On Jan. 5, 1836, and Sept. 1840.'), 'On January 5, eighteen thirty-six, and September eighteen forty.');
  assert.equal(say('(December 16, 1813 - March 6, 1893) A native'), '(December 16, eighteen thirteen to March 6, eighteen ninety-three) A native');
  assert.equal(say('Siege of Bexar, Dec. 5-6, 1835.'), 'Siege of Bexar, December 5 to 6, eighteen thirty-five.');
  assert.equal(say('Established c. 1877 Historic Texas Cemetery - 2010'), 'Established about eighteen seventy-seven. Historic Texas Cemetery, twenty ten');
});

test('endings and notes', () => {
  assert.equal(say('treasured residences. Recorded Texas Historic Landmark - 1966'),
    'treasured residences. Recorded Texas Historic Landmark, nineteen sixty-six');
  assert.equal(say('promise of Civil Rights for all. (2016)'), 'promise of Civil Rights for all.');
  assert.equal(say('served the county. (1975) [See names on back]'), 'served the county.');
  assert.equal(say('Advancement of Colored People (NAACP)–now the oldest'), 'Advancement of Colored People (NAACP), now the oldest');
});

test('placeholders are skipped', () => {
  for (const p of ['--', 'Marker pending', 'RTHL medallion only', 'N/A', '- - -', '[No text--medallion only]', '-- (RTHL medallion)']) {
    assert.equal(say(p), '', p);
  }
  assert.notEqual(say('Established 1856 Historic Texas Cemetery – 2006'), '');
});

test('initials and titles read smoothly (rules v5)', () => {
  assert.equal(say('the Rev. John H. Jones preached'), 'the Reverend John H Jones preached');
  assert.equal(say('his father, W.P. Allen, sold'), 'his father, W P Allen, sold');
  assert.equal(say('the Rev.J.W. Thomas and the Rt. Rev. James Johnston'), 'the Reverend J W Thomas and the Right Reverend James Johnston');
  assert.equal(say('served in Company A. The regiment'), 'served in Company A. The regiment');
  assert.equal(say('after World War I. Veterans returned'), 'after World War I. Veterans returned');
  assert.equal(say('the U.S. Army arrived'), 'the U.S. Army arrived');
});

test('years read as years (rules v5)', () => {
  assert.equal(say('built in 1936.'), 'built in nineteen thirty-six.');
  assert.equal(say('In 1900, 1905 and 2008'), 'In nineteen hundred, nineteen oh five and two thousand eight');
  assert.equal(say('during the 1930s and 1800s'), 'during the nineteen thirties and eighteen hundreds');
  assert.equal(say('dedicated in 2016 by'), 'dedicated in twenty sixteen by');
  assert.equal(say('on FM 1826 near Loop 1604'), 'on Farm to Market Road 1826 near Loop 1604');
  assert.equal(say('Lodge No. 1450 bought 1500 acres for $1850'), 'Lodge Number 1450 bought 1500 acres for $1850');
  assert.equal(say('a population of 1,936 people'), 'a population of 1,936 people');
  assert.equal(say('In 1921 workers razed it; in 1870 members met'), 'In nineteen twenty-one workers razed it; in eighteen seventy members met');
  assert.equal(say('C. A. Norred became minister'), 'C A Norred became minister');
  assert.equal(say('M. E. and Estela Garcia House'), 'M E and Estela Garcia House');
  assert.equal(say('The Rev. James E. and Fannie F. Ferguson'), 'The Reverend James E and Fannie F Ferguson');
  assert.equal(say('Lodge No. 371, A.F. & A.M. The lodge'), 'Lodge Number 371, A F and A M. The lodge');
});

test('old names, states and other abbreviations (rules v6)', () => {
  assert.equal(say('sold to Wm. Smith and Geo. W. Jones'), 'sold to William Smith and George W Jones');
  assert.equal(say('Jas. and Chas. Brown'), 'James and Charles Brown');
  assert.equal(say('born in Tenn. in 1820, moved to Memphis, Tenn. Later'), 'born in Tennessee in eighteen twenty, moved to Memphis, Tennessee. Later');
  assert.equal(say('Miss Smith taught school'), 'Miss Smith taught school');
  assert.equal(say('came from Raleigh, N.C. and settled'), 'came from Raleigh, North Carolina and settled');
  assert.equal(say('the Univ. of Texas Dept. of History'), 'the University of Texas Department of History');
  assert.equal(say('est. 1890, approx. 2,000 sq. ft.'), 'established eighteen ninety, approximately 2,000 square feet');
});
