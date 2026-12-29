// CHECK ONLY, never merge: what the service answers for „Flughafen“ on Sal (asked like the app does).
const url = process.argv[2], VERSION = process.env.VERSION;
const headers = VERSION ? { "Cloudflare-Workers-Version-Overrides": `${process.env.WORKER ?? "onpath-search-trial"}="${VERSION}"` } : {};
const AT = { "Santa Maria, Sal": [16.6, -22.9], "Espargos, Sal": [16.75, -22.95], Hilden: [51.17, 6.93] };
const km = (a, b, c, d) => { const r = Math.PI / 180, h = Math.sin((c - a) * r / 2) ** 2 + Math.cos(a * r) * Math.cos(c * r) * Math.sin((d - b) * r / 2) ** 2; return 12742 * Math.asin(Math.sqrt(h)); };
for (const [q, ...places] of [["Flughafen", "Santa Maria, Sal", "Espargos, Sal", "Hilden"], ["Flughafen Sal", "Santa Maria, Sal", "Espargos, Sal", "Hilden"], ["Airport", "Santa Maria, Sal"], ["Aeroporto", "Santa Maria, Sal"], ["Amílcar Cabral", "Santa Maria, Sal"], ["Flughafen Düsseldorf", "Santa Maria, Sal", "Hilden"], ["Bahnhof", "Santa Maria, Sal"]]) for (const at of places) {
  const [lat, lon] = AT[at], t = performance.now();
  const r = await fetch(`${url}/api/?q=${encodeURIComponent(q)}&lat=${lat}&lon=${lon}&limit=10&lang=de`, { headers });
  const text = await r.text(), rows = r.ok ? JSON.parse(text).features : [];
  console.log(`ASK ${q} @ ${at}: ${r.status}, ${(performance.now() - t).toFixed(0)} ms, version ${r.headers.get("x-version")}, ${rows.length} rows`);
  for (const f of rows) { const [x, y] = f.geometry.coordinates, p = f.properties; console.log(`   ${km(lat, lon, y, x).toFixed(1)} km  ${p.name} [${p.osm_key}=${p.osm_value}] ${[p.city, p.state, p.country].filter(Boolean).join(", ")}`); }
  await new Promise((d) => setTimeout(d, 400));
}
