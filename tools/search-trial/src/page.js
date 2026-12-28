// The page that measures from a phone: opened once, it asks for about a minute and shows a result to copy. Nothing is stored.

/** Runs in the page (and in the tests): [ask](path) → { ms, body }, [wait](ms), [say](done of all). */
export async function measure(ask, wait, say) {
  const QUESTIONS = ["Bozn", "Meraan", "Olive Hilden", "Restaurant Olive in Hilden", "Mittelstraße 40 Hilden", "Laurinstraße 5 Algund", "Rue des Clefs Colmar", "Insbruck"];
  const ROUNDS = 3, PAUSE = 8000, GAP = 200, PINGS = 5;
  const net = [], cold = [], warm = [], why = {}, all = ROUNDS * (PINGS + 2 * QUESTIONS.length);
  let done = 0, failed = 0, place = "?";
  const one = async (path, keep) => {
    try { keep(await ask(path)); } catch (e) { // the service's own errors by their number, the rest is the way there
      failed++;
      const reason = /^\d{3}$/.test(e?.message) ? "Dienst " + e.message : e?.name === "TimeoutError" ? "Zeitlimit" : e?.name === "TypeError" ? "Netz" : "Antwort unlesbar";
      why[reason] = (why[reason] ?? 0) + 1;
    }
    say(++done, all);
    await wait(GAP);
  };
  for (let r = 0; r < ROUNDS; r++) {
    if (r) await wait(PAUSE); // the phone's connection falls asleep, as between two searches
    for (const [list, more] of [[cold, "&cold=1"], [warm, ""]])
      for (const q of QUESTIONS) await one("search?q=" + encodeURIComponent(q) + more, ({ ms, body: { trial } }) => {
        place = trial.colo ?? place;
        list.push({ ms, storage: trial.steps.reduce((s, x) => s + x.ms, 0), fresh: trial.fresh });
      });
    for (let k = 0; k < PINGS; k++) await one("ping", ({ ms }) => net.push(ms));
  }
  const at = (list, part) => { const v = [...list].sort((a, b) => a - b); return v.length ? Math.round(v[Math.min(v.length - 1, Math.ceil(v.length * part) - 1)]) : NaN; };
  const line = (list) => {
    const way = at(net, 0.5), ms = list.map((x) => x.ms);
    return { half: at(ms, 0.5), most: at(ms, 0.9), storage: at(list.map((x) => x.storage), 0.5), rest: at(list.map((x) => Math.max(0, x.ms - way - x.storage)), 0.5) };
  };
  return { net: at(net, 0.5), cold: line(cold), warm: line(warm), fresh: [...cold, ...warm].filter((x) => x.fresh).length, count: cold.length + warm.length, failed, why, place };
}

/** The result as text; the limits are the trial's (README.md). */
export function report(r) {
  const part = (title, x, limit) => `${title}: ${x.most < limit ? "Ziel erreicht" : "Ziel verfehlt"}
  9 von 10 Antworten unter ${x.most} ms (Ziel ${limit} ms)
  Mitte ${x.half} ms, davon Netz ${r.net}, Speicher ${x.storage}, Rest ${x.rest} ms`;
  return `Suche auf Abruf, ${r.count} Suchen über ${r.place}
${part("Alles neu gelesen", r.cold, 1000)}
${part("Orte schon im Speicher", r.warm, 500)}
Frisch gestartet: ${r.fresh}, Fehler: ${r.failed}${r.failed ? ` (${Object.entries(r.why).map(([k, n]) => `${n} × ${k}`).join(", ")})` : ""}`;
}

const LICENCE = `<p><small lang="en">The search index is a derivative of OpenStreetMap data under the <a href="https://opendatacommons.org/licenses/odbl/1-0/">ODbL</a>. <a href="https://github.com/happychriss/OnPath/tree/main/tools/search-trial">Build it yourself with this code</a>, or ask us for the files: <a href="mailto:info@onpath.earth">info@onpath.earth</a>. <a href="/sources">All sources, with the dates of the map extracts</a></small></p>`;

/** Beside the extracts at /sources: who else is in Overture's towns (https://docs.overturemaps.org/attribution/). Plain text. */
export const TOWNS_FROM = `
The towns come from Overture Maps divisions: © OpenStreetMap contributors, Overture Maps Foundation (ODbL), https://docs.overturemaps.org/attribution/
Among them, changed for this index:
Land Information New Zealand (LINZ), CC BY 4.0, https://www.linz.govt.nz/
Esri Community Maps contributors, CC BY 4.0, https://communitymaps.arcgis.com/home/
CC BY 4.0: https://creativecommons.org/licenses/by/4.0/
`;

/** What production says at its address. */
export const ABOUT = `<!DOCTYPE html>
<html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><meta name="robots" content="noindex"><title>OnPath place search</title></head>
<body><h1>OnPath place search</h1><p>The place search of the <a href="https://onpath.earth">OnPath</a> app and planner. © OpenStreetMap contributors, Overture Maps Foundation</p>
${LICENCE}</body></html>`;

export const PAGE = `<!DOCTYPE html>
<html lang="de"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><meta name="robots" content="noindex">
<title>OnPath: Suche messen</title>
<style>
:root{color-scheme:light dark}
body{font:17px/1.5 system-ui,sans-serif;margin:0 auto;padding:24px 16px;max-width:34rem}
h1{font-size:1.4rem;margin:0 0 .5rem}
progress{width:100%;height:12px}
pre{font:15px/1.5 system-ui,sans-serif;white-space:pre-wrap;border:1px solid #8886;border-radius:8px;padding:12px}
button{font:inherit;min-height:48px;padding:0 20px}
small{opacity:.75}
</style></head><body>
<h1>Suche messen</h1>
<p id="state">Läuft etwa eine Minute. Bitte die Seite offen lassen.</p>
<progress id="bar" max="1" value="0"></progress>
<pre id="result" hidden></pre>
<button id="copy" hidden>Ergebnis kopieren</button>
<p><small>Feste Testfragen, kein Standort, nichts wird gespeichert.<br>© OpenStreetMap contributors, Overture Maps Foundation</small></p>
${LICENCE}
<script type="module">
const measure = ${measure};
const report = ${report};
const el = (id) => document.getElementById(id);
let hidden = document.hidden;
document.addEventListener("visibilitychange", () => { hidden ||= document.hidden; });
navigator.wakeLock?.request("screen").catch(() => {}); // expected: not every browser keeps the screen on
const ask = async (path) => {
  const t = performance.now(), r = await fetch(path, { cache: "no-store", signal: AbortSignal.timeout(15000) });
  if (!r.ok) throw new Error(r.status); // before the body: Cloudflare's own error pages are not JSON
  const body = await r.json();
  return { ms: performance.now() - t, body };
};
const r = await measure(ask, (ms) => new Promise((ok) => setTimeout(ok, ms)), (n, all) => { el("bar").value = n / all; });
el("state").textContent = !r.count ? "Keine Antwort erhalten. Bitte die Seite neu laden." : hidden ? "Die Seite war zwischendurch im Hintergrund. Bitte neu laden und offen lassen." : "Fertig.";
el("bar").hidden = true;
if (r.count) {
  el("result").textContent = report(r);
  el("result").hidden = el("copy").hidden = false;
  el("copy").onclick = async () => { await navigator.clipboard.writeText(report(r)); el("copy").textContent = "Kopiert"; };
}
</script></body></html>`;
