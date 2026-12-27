// How long the service online takes to answer, as the app asks it (one after the other, at most 4 a second; WAIT = more milliseconds between them for production, which lets one address ask 60 times a minute):
//   node time_service.mjs https://search-test.free-your-pictures.org QUESTIONS.tsv [COUNT]
// VERSION = the id of a version that only waits beside the one online (deploy): it is asked instead, and nothing else may answer.
// "from" is where the asking machine reaches the network, "runs in" where the service works (beside its storage in Europe).
// "way alone" is an empty answer, there and back. After that three answers in full, as an example for the app.
import { readFile } from "node:fs/promises";

const [url, list, count = "150"] = process.argv.slice(2), wait = (ms) => new Promise((done) => setTimeout(done, ms));
const VERSION = process.env.VERSION, headers = VERSION ? { "Cloudflare-Workers-Version-Overrides": `${process.env.WORKER ?? "onpath-search-trial"}="${VERSION}"` } : {};
const HILDEN = "&lat=51.17&lon=6.93&limit=10&lang=de";
let failed = 0, roundTrip = 0;
const wayAlone = [];

async function ask(path) {
  const t = performance.now();
  const r = await fetch(url + path, { headers }).catch((e) => ({ ok: false, status: e.cause?.code ?? e.message }));
  const text = r.ok ? await r.text() : "", ms = performance.now() - t;
  if (!r.ok) { failed++; console.log(`failed: ${r.status}`); }
  if (r.ok && VERSION && r.headers.get("x-version") !== VERSION) { console.log("another version answered"); process.exit(1); }
  await wait(Math.max(0, Number(process.env.WAIT ?? 260) - ms));
  return { ms, text, ok: r.ok, at: r.headers?.get("cf-placement") };
}

function line(name, list, there = true) {
  if (!list.length) return console.log(`${name.padEnd(34)}no answer`);
  const v = list.toSorted((a, b) => a - b);
  const way = there && roundTrip && list !== wayAlone ? `, 9 of 10 without the way under ${Math.max(0, v[Math.floor(v.length * 0.9)] - roundTrip).toFixed(0)} ms` : "";
  console.log(`${name.padEnd(34)}${String(v.length).padStart(4)}  median ${v[v.length >> 1].toFixed(0)} ms, 9 of 10 under ${v[Math.floor(v.length * 0.9)].toFixed(0)} ms, most ${v.at(-1).toFixed(0)} ms, under 1 s ${Math.round(100 * v.filter((ms) => ms < 1000).length / v.length)} %${way}`);
}

const dev = (await readFile(list, "utf8")).trim().split("\n").map((l) => l.split("\t")).filter((q) => q[1] === "dev");
const step = Math.max(1, dev.length / Number(count)), questions = Array.from({ length: Math.min(dev.length, Number(count)) }, (_, i) => dev[Math.floor(i * step)]);
const first = await ask(`/search?q=Meran${HILDEN}`);
if (!first.ok) process.exit(1);
console.log(`first answer ${first.ms.toFixed(0)} ms, from ${JSON.parse(first.text).trial.colo}, runs in ${first.at ?? "the same place"}`);
for (let i = 0; i < 20; i++) wayAlone.push((await ask("/ping")).ms);
line("way alone", wayAlone);
roundTrip = wayAlone.toSorted((a, b) => a - b)[10];
for (const [name, more] of [["the app's question", ""], ["the same, as after a start", "&start=1"], ["the same, everything read anew", "&cold=1"]]) {
  const all = [], groups = new Map();
  for (const [group, , text, , , lat, lon] of more ? questions.filter((_, i) => i % 3 === 0) : questions) {
    const a = await ask(`/api/?q=${encodeURIComponent(text)}&lat=${lat}&lon=${lon}&limit=10&lang=de${more}`);
    if (!a.ok) continue;
    all.push(a.ms);
    groups.set(group.split(",")[0], [...groups.get(group.split(",")[0]) ?? [], a.ms]);
  }
  line(name, all);
  if (!more) { // a worker's clock stands still while it computes: what it counts itself is the storage alone
    const storage = [];
    for (const [, , text, , , lat, lon] of questions.filter((_, i) => i % 3 === 1)) {
      const a = await ask(`/search?q=${encodeURIComponent(text)}&lat=${lat}&lon=${lon}`);
      if (a.ok) storage.push([JSON.parse(a.text).trial.ms, a.ms - roundTrip]);
    }
    line("  waiting for the storage", storage.map(([s]) => s), false);
    line("  computing", storage.map(([s, all]) => Math.max(0, all - s)), false);
  }
  if (!more) for (const [group, ms] of [...groups].sort()) line(`  ${group}`, ms);
}
// where the time goes: each step of the slowest ones, everything read anew, near by and for a journey planned at home
const world = (await readFile(list.replace(/[^/]*$/, "world.tsv"), "utf8").catch(() => "")).split("\n").map((l) => l.split("\t")).filter((q) => q[1] === "dev" && /^(address|restaurant)/.test(q[0]));
const abroad = Array.from({ length: Math.min(60, world.length) }, (_, i) => world[Math.floor(i * world.length / 60)]);
for (const [name, some, from] of [["Europe, anew, near by", questions.filter((_, i) => i % 3 === 0)], ["the world, anew, near by", abroad], ["the world, anew, from Hilden", abroad, HILDEN], ["the world, again, from Hilden", abroad, HILDEN, true]]) {
  const all = [];
  for (const [group, , text, , , lat, lon] of some) {
    const a = await ask(`/search?q=${encodeURIComponent(text)}${from ?? `&lat=${lat}&lon=${lon}`}${name.includes("anew") ? "&cold=1" : ""}`);
    if (a.ok) all.push({ ...a, group, text, trial: JSON.parse(a.text).trial });
  }
  line(name, all.map((a) => a.ms));
  for (const what of ["reads", "kB"]) { const v = all.map((a) => a.trial[what]).sort((a, b) => a - b); if (v.length) console.log(`  ${what.padEnd(32)}${String(v.length).padStart(4)}  median ${v[v.length >> 1]}, 9 of 10 under ${v[Math.floor(v.length * 0.9)]}, most ${v.at(-1)}`); }
  for (const a of all.sort((x, y) => y.ms - x.ms).slice(0, 12)) console.log(`  ${a.ms.toFixed(0)} ms, storage ${a.trial.ms} ms, ${a.trial.reads} reads, ${a.trial.kB} kB · ${a.group} · ${a.text} · ${a.trial.steps.map((s) => `${s.name} ${s.reads}: ${s.ms}`).join(", ")}`);
}
for (const q of ["Restaurant Olive in Hilden", "Mittelstraße 40 Hilden", "Meraan"]) console.log(`${q}: ${(await ask(`/api/?q=${encodeURIComponent(q)}${HILDEN}`)).text.slice(0, 2500)}`);
if (failed) { console.log(`${failed} failed`); process.exit(1); }
