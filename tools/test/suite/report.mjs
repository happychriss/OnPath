// The full suite's short report (owner 2026-12-11): bericht.md, one line a step – grün / rot / nicht gelaufen; at red one
// sentence (expected – seen) and the picture's path. Logs stay in the <Ablauf>.log files, never here.
// Usage: node tools/test/suite/report.mjs [--out dir]
import fs from 'node:fs';
import path from 'node:path';
import { args } from './lib/steps.mjs';

const a = args();
const files = fs.existsSync(a.out) ? fs.readdirSync(a.out).filter((f) => /^Ablauf\d+\.json$/.test(f)).sort() : [];
const out = [`# Volle Testsuite – Bericht`, '', `Stand ${new Date().toISOString().slice(0, 16).replace('T', ' ')} UTC`, ''];
for (const f of files) {
  const ablauf = f.replace('.json', '');
  const r = JSON.parse(fs.readFileSync(path.join(a.out, f), 'utf8'));
  out.push(`## ${ablauf}`);
  for (const [k, s] of Object.entries(r).sort((x, y) => Number(x[0].slice(7)) - Number(y[0].slice(7)))) {
    const mark = s.state === 'grün' ? '✓' : s.state === 'rot' ? '✗' : '–';
    out.push(`- ${mark} ${k} ${s.name}: ${s.state}${s.why ? ` – ${s.why}` : ''}${s.shot ? ` (Bild: ${s.shot})` : ''}`);
  }
  out.push('');
}
fs.mkdirSync(a.out, { recursive: true });
fs.writeFileSync(path.join(a.out, 'bericht.md'), out.join('\n'));
console.log(out.join('\n'));
