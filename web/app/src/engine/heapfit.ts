// Whether a plan's routing data fits the browser's JS heap (owner 2026-11-29 12:41, „Speicherbedarf pro Strecke
// abschätzen“). An engine out of memory in Chromium takes the WHOLE TAB down – the worker runs in the page's process, the
// page cannot catch it – so a plan whose data needs more than the heap has is refused before anything is downloaded, with
// the existing „Zu lange Route für die Berechnung“ (no new words). Pure – test/heapfit-check.mjs.
//
// MEASURED (hp, Ryzen 7 5850U, 32 GB, Chromium via Playwright, 2026-11-29, hike T2 from Hilden, the heap held with
// --js-flags=--max-old-space-size; the numbers are what the page reads as performance.memory.jsHeapSizeLimit; the whole
// tab died – München after 13 s while its data was read in, Budapest after 94 s in the search):
//   München  142 MB routing data – died at a 468 MB limit, routed at 497 MB  → needs 3.3–3.5 × the data
//   Budapest 179 MB routing data – died at a 561 MB limit, routed at 631 MB  → needs 3.1–3.5 × the data
// [HEAP_PER_DATA] is the high end, [HEAP_SHARE] a margin on top. A normal desktop Chrome has a limit of about 2–4 GB (this
// computer: 3586 MB) – there the check refuses nothing a leg below the fixed limit needs (WebApi.BROWSER_CAP_KM).
// Firefox and Safari tell no heap limit (0): nothing is refused here – Firefox's crashed worker is caught (client.ts),
// Safari keeps its cautious km limit (main.ts routeMemoryMb).

/** JS heap MB (as jsHeapSizeLimit counts) per MB of routing data in the engine (measured, see above). */
export const HEAP_PER_DATA = 3.5;
/** The share of the heap limit the routing data's need may take. */
export const HEAP_SHARE = 0.95;

/** The heap MB routing data of [dataBytes] needs ([HEAP_PER_DATA]). */
export function heapNeedMb(dataBytes: number): number {
  return (dataBytes / 1e6) * HEAP_PER_DATA;
}

/** Whether routing data of [dataBytes] in all fits a heap of [limitMb] MB; [limitMb] 0 or unknown = not known → fits. */
export function dataFits(dataBytes: number, limitMb: number): boolean {
  return !(limitMb > 0) || heapNeedMb(dataBytes) <= limitMb * HEAP_SHARE;
}
