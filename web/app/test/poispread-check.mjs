// Signs moved apart in quiet surroundings (src/poispread.ts) against the app's own cases – core/src/test/…/cells/
// PoiSpreadTest.kt, the same numbers. Plain Node: node test/poispread-check.mjs [pois.geojson …] – with files, also how many
// signs of each cell move and how long it takes.
import fs from 'node:fs';
const S = await import('../src/poispread.ts');
const D = await import('../src/poidensity.ts');
let bad = 0;
const ok = (cond, what) => { console.log((cond ? 'ok   ' : 'FAIL ') + what); if (!cond) bad++; };
const X = D.mercX(11.10), Y = D.mercY(46.62), m = 1 / (40_075_016.686 * 0.68684);
const at = (kind, east, south, more = {}) => S.sign(X + east * m, Y + south * m, { kind, named: true, pr: 0, dz: 0, merged: false, detail: false, ...more });
const shiftsAt = (z, ...p) => Object.fromEntries(S.shifts(p)[z - S.MIN_ZOOM]);
const same = (a, b) => JSON.stringify(a) === JSON.stringify(b);

{
  const pair = [at('restaurant', 30, 5), at('lift', 0, 0)];
  ok(same(shiftsAt(13, ...pair), { 0: [31, 0] }) && same(shiftsAt(14, ...pair), { 0: [26, 0] }) && same(shiftsAt(15, ...pair), { 0: [17, 0] })
    && same(shiftsAt(16, ...pair), {}), 'a lift and an inn alone stand side by side, the lift on its place');
  const spot = shiftsAt(13, at('spring', 0, 0), at('hut', 0, 0));
  ok(same(Object.keys(spot), ['0']) && Math.abs(spot[0][0]) >= 28, 'two places on one spot part, only the less important one moves');
}
{
  const town = Array.from({ length: 36 }, (_, i) => at('restaurant', (i % 6) * 60, Math.floor(i / 6) * 60, { pr: i }));
  ok([13, 14, 15, 16].every((z) => same(shiftsAt(z, ...town), {})), 'a town stays as it was');
  const busy = [at('lift', 0, 0), at('cafe', 20, 0), at('cafe', 400, 0), at('cafe', -400, 0), at('cafe', 0, 400), at('cafe', 0, -400)];
  ok(same(shiftsAt(13, ...busy), {}) && same(Object.keys(shiftsAt(13, ...busy.slice(0, 5))), ['1']), 'four others near: not quiet, three: quiet');
  ok(same(shiftsAt(13, at('lift', 0, 0), at('restaurant', 30, 0), at('viewpoint', 290, 0)), {}), 'a sign never moves onto another');
}
{
  const stops = [at('lift', 0, 0), at('bus', 10, 0, { merged: true }), at('bus', 12, 0, { detail: true })];
  ok(at('parking', 0, 0) === null && same(shiftsAt(13, at('lift', 0, 0), at('cafe', 10, 0, { dz: 17 })), {})
    && same(Object.keys(shiftsAt(13, ...stops)), ['1']) && same(Object.keys(shiftsAt(16, ...stops)), ['2']), 'only signs drawn at the zoom count');
  const [x] = S.onScreen(14, { x14: 20, y14: -10 }), [, y] = S.onScreen(14.5, { x14: 20, y14: -10 });
  ok(Math.abs(x - 17) < 1e-9 && Math.abs(y + 8.85) < 1e-9 && same(S.onScreen(13.9, { x14: 20 }), [0, 0]) && same(S.onScreen(17, { x14: 20 }), [0, 0]),
    'a click finds the sign where it is drawn');
}
{
  const f = (id, kind, lon, more = {}) => ({ type: 'Feature', geometry: { type: 'Point', coordinates: [lon, 46.62] }, properties: { id, kind, name: id, ...more } });
  const feats = [f('l', 'lift', 11.1, { x15: 9, y15: 9 }), f('r', 'restaurant', 11.1002), f('odd', 'cafe', 'x'),
    f('d', 'lift', 11.2, { lift_kind: 'drag' }), f('i', 'restaurant', 11.2002), { type: 'Feature', geometry: null, properties: null }];
  const n = S.applySpread(feats);
  ok(n === 1 && !('x15' in feats[0].properties) && feats[1].properties.x13 > 0 && feats[1].properties.y13 === 0 && !('x13' in feats[4].properties),
    'features: the shift on the inn, none beside a drag lift (no sign), a stale one gone, odd ones left');
}
for (const file of process.argv.slice(2)) {
  const fc = JSON.parse(fs.readFileSync(file, 'utf8'));
  D.applyDensity(fc.features);
  const t0 = performance.now(), n = S.applySpread(fc.features);
  console.log(`${file}: ${fc.features.length} POIs, ${n} moved apart – ${Math.round(performance.now() - t0)} ms`);
}
if (bad) process.exitCode = 1; // no exit here: poidensity-check.mjs (CI, web.yml) runs these cases too
