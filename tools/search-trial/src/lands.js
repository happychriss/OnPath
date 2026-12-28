// The country a question names beside the place: "Santo Antão Kap Verden", "Korsika, Frankreich".
import { tokens } from "./names.js";

const LANGS = "de en fr it es nl pt pl cs sl hr sv nb da fi hu".split(" ");
// as people also say it; the lists of Intl have one name for each language
const ALSO = {
  CV: "Kapverden, Kap Verden, Kap Verde, Kapverdische Inseln", GB: "England, Schottland, Scotland, Wales, Großbritannien, Great Britain, UK, Écosse, Scozia, Escocia", US: "USA, Amerika, America, United States of America",
  NL: "Holland, Niederlande", CZ: "Czech Republic, Tschechische Republik", BY: "Weißrussland", MK: "Mazedonien, Macedonia", MM: "Burma, Birma", TR: "Turkey", CI: "Elfenbeinküste, Ivory Coast", LK: "Ceylon", TL: "Osttimor, East Timor",
  AE: "Emirate, UAE", IE: "Republik Irland", KR: "Korea, South Korea", CN: "China", RU: "Russland", BA: "Bosnien, Bosnia", TT: "Trinidad und Tobago, Trinidad and Tobago", ST: "São Tomé und Príncipe",
};
// parts of a country that have a code of their own
const PARTS = { FR: "RE GP MQ GF YT NC PF PM WF BL MF", US: "PR GU VI AS MP", NL: "CW AW SX BQ", DK: "FO GL", NO: "SJ", FI: "AX", CN: "HK MO", GB: "JE GG IM" };
// not the old codes, which Intl gives the name of today's country: DD is no Germany, YD no Yemen
const current = (code) => new Intl.Locale(`und-${code}`).region === code && !/^(EU|EZ|UN|XA|XB|ZZ|Q[M-Z]|X[A-J])$/.test(code);
const plain = (s) => tokens(s).join(" ");
let names;

function all() {
  const out = new Map(), add = (name, code) => { const p = plain(name); if (p.length > 1 && !out.has(p)) out.set(p, code); };
  for (const [code, some] of Object.entries(ALSO)) some.split(",").forEach((n) => add(n, code));
  const letters = [..."ABCDEFGHIJKLMNOPQRSTUVWXYZ"], codes = letters.flatMap((a) => letters.map((b) => a + b)).filter(current);
  for (const lang of LANGS) {
    const of = new Intl.DisplayNames([lang], { type: "region", fallback: "none" });
    for (const code of codes) { const name = of.of(code); if (name) add(name, code); }
  }
  return out;
}

/** { codes, rest, said }: the country that ends or begins [text], the other words as they were written, and the country's own words.
 *  null: it names none, or nothing else. */
export function landIn(text) {
  const pieces = text.split(/[\s,]+/).filter((p) => tokens(p).length);
  names ??= all();
  // the country usually ends the text: "Granada Nicaragua" is not the island of Grenada
  for (const ends of [true, false]) for (let n = Math.min(5, pieces.length - 1); n > 0; n--) {
    const cut = ends ? pieces.length - n : n, head = pieces.slice(0, cut), tail = pieces.slice(cut), [land, rest] = ends ? [tail, head] : [head, tail];
    const said = plain(land.join(" ")), code = names.get(said);
    if (code) return { codes: [code, ...(PARTS[code]?.split(" ") ?? [])], rest: rest.join(" "), said };
  }
  return null;
}

/** The code of the country that is all of [text]: "Schweiz" is CH. null: no country is called so. */
export function landNamed(text) {
  names ??= all();
  return names.get(plain(text)) ?? null;
}
