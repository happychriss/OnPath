// What this service knows itself, said in every answer to the app: where it need not ask another search as well. Boxes: west, south, east, north.
// Europe, drawn roughly and rather too small: from the Azores to Moscow without North Africa, the Levant and Greenland; the Canaries and Madeira lie outside.
export const COVERAGE = [{
  kinds: ["place", "peak", "address", "poi"],
  boxes: [
    [-32, 34, -10, 67.5], // Iceland and the Azores; Greenland's coast is out
    [-10, 35.97, -1, 72], // Tarifa; Morocco is out
    [-1, 37.6, 11.6, 72], // Algeria and Tunisia are out
    [11.6, 34, 35, 72], // Sicily and Cyprus
    [35, 37, 40, 72], // Syria and Lebanon are out
  ],
}];
