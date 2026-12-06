// Where the planner opens (owner 2026-12-06 09:48, „mit meran starten ist irgendwie seltsam“): a second visit opens where
// the map was left (the last view, kept in this browser); a first visit without one opens as before (Meran); a link with a
// place (?at=) goes first. Usage: node test/start-view-smoke.mjs [segmentsDir]
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { chromium } from '@playwright/test';
import { serve } from './serve.mjs';

const here = path.dirname(fileURLToPath(import.meta.url));
const segments = path.resolve(process.argv[2] ?? '/home/user/build/routing-test/segments');
const { server, url } = await serve({ dist: path.resolve(here, '../dist'), segments });
const browser = await chromium.launch({ args: ['--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader'] });
const fails = [];
const check = (ok, what) => { console.log((ok ? 'ok   ' : 'FAIL ') + what); if (!ok) fails.push(what); };
const ready = (p) => p.waitForFunction(() => document.body.dataset.engine === 'ready' && window.__map, null, { timeout: 120_000 });
const view = (p) => p.evaluate(() => { const c = window.__map.getCenter(); return { lng: c.lng, lat: c.lat, zoom: window.__map.getZoom() }; });
const near = (a, b) => Math.abs(a.lng - b.lng) < 0.01 && Math.abs(a.lat - b.lat) < 0.01 && Math.abs(a.zoom - b.zoom) < 0.1;
const MERAN = { lng: 11.16, lat: 46.67, zoom: 12 };

const ctx = await browser.newContext({ viewport: { width: 1280, height: 800 } });
let p = await ctx.newPage();
await p.goto(url + 'index.html'); await ready(p);
check(near(await view(p), MERAN), `first visit, nothing kept: opens as before (Meran) ${JSON.stringify(await view(p))}`);
// the user moves the map somewhere else
const there = { lng: 6.9578, lat: 50.9413, zoom: 11.5 }; // Köln
await p.evaluate((v) => window.__map.jumpTo({ center: [v.lng, v.lat], zoom: v.zoom }), there);
await p.waitForTimeout(1500);
await p.close();
p = await ctx.newPage();
await p.goto(url + 'index.html'); await ready(p);
check(near(await view(p), there), `second visit: opens where the map was left ${JSON.stringify(await view(p))}`);
// a link with a place goes first
await p.goto(url + 'index.html?at=11.30,47.26,13'); await ready(p);
check(near(await view(p), { lng: 11.30, lat: 47.26, zoom: 13 }), `a link with a place (?at=) goes first ${JSON.stringify(await view(p))}`);
console.log(fails.length ? `\n${fails.length} FAILED` : '\nall ok');
await browser.close(); server.close(); process.exit(fails.length ? 1 : 0);
