// The memory check's two measured points (heapfit.ts, owner 2026-11-29): Chromium's tab died at these heap limits and
// routed at the next – the check must refuse where it died and must let a normal desktop heap (4 GB) through.
// Plain Node (strips the TypeScript types). Usage: node test/heapfit-check.mjs
import { dataFits, heapNeedMb } from '../src/engine/heapfit.ts';

const fails = [];
const check = (ok, what) => { console.log((ok ? 'ok   ' : 'FAIL ') + what); if (!ok) fails.push(what); };
const MB = 1e6;
// measured 2026-11-29 (hp, Chromium, hike T2 from Hilden): [data MB, jsHeapSizeLimit where the tab died, where it routed]
for (const [name, data, died, routed] of [['München', 142, 468, 497], ['Budapest', 179, 561, 631]]) {
  check(!dataFits(data * MB, died), `${name} (${data} MB data, needs ~${Math.round(heapNeedMb(data * MB))} MB): refused at ${died} MB – the tab died there`);
  check(heapNeedMb(data * MB) >= routed * 0.95, `${name}: the estimate is not below what it really took (routed at a ${routed} MB limit)`);
  check(dataFits(data * MB, 4096), `${name}: fits a 4 GB heap (a normal desktop Chrome)`);
}
check(dataFits(500 * MB, 0), 'no heap limit known (Firefox, Safari): never refused here');
if (fails.length) { console.log(`${fails.length} FAILED`); process.exit(1); }
console.log('all ok');
