// The hidden line a path's name stands on (src/namelines.ts) against the app's cases – core/src/test/…/map/NameLinesTest.kt.
// Plain Node: node test/namelines-check.mjs
const { lifted, lift } = await import('../src/namelines.ts');
let bad = 0;
const ok = (cond, what) => { console.log((cond ? 'ok   ' : 'FAIL ') + what); if (!cond) bad++; };
const LAT = 46.7, cos = Math.cos(LAT * Math.PI / 180), k = 111_320 * cos, px = (z) => 78_271.517 * cos / 2 ** z;
const at = (east, north) => [11.2 + east / k, LAT + north / 110_540], xy = (p) => [(p[0] - 11.2) * k, (p[1] - LAT) * 110_540];

ok([13, 14.3, 17].every((z) => [[at(0, 0), at(900, 0)], [at(900, 0), at(0, 0)]].every((l) => {
  const up = lifted(l, z);
  return up.length === 1 && up[0].map(xy).every((p) => Math.abs(p[1] - lift(z) * px(z)) < 0.2);
})), 'a straight path gets its name above, whichever way it is drawn');
{
  const path = Array.from({ length: 121 }, (_, i) => at(i * 10, 25 * Math.sin(i * 0.7)));
  const [up, ...more] = lifted(path, 13).map((l) => l.map(xy)), slope = up.slice(1).map((p, i) => (p[1] - up[i][1]) / (p[0] - up[i][0]));
  ok(!more.length && slope.slice(1).every((s, i) => Math.abs(s - slope[i]) < 0.2), 'a winding path gives a calm line');
  ok(up.every((u) => Math.min(...path.map(xy).map((p) => Math.hypot(p[0] - u[0], p[1] - u[1]))) > 6 * px(13)), '… that stays above it');
}
{
  const legs = lifted([at(0, 0), at(800, 100), at(0, 400)], 14), m = xy(legs[0][Math.floor(legs[0].length / 2)]);
  ok(legs.length === 2 && m[1] > m[0] / 8 + 5 * px(14), 'a hairpin is cut: the name is above both legs');
}
ok(!lifted([at(0, 0)], 13).length && !lifted([at(0, 0), at(0, 0)], 13).length
  && lifted([at(0, 0), at(0, 900)], 13)[0].map(xy).every((p) => Math.abs(p[0]) > 9 * px(13)), 'odd lines; a path straight north: beside it');
if (bad) process.exitCode = 1;
