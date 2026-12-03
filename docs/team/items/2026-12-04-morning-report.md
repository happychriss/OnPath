# Morgenbericht 04.12.2026 (Captain, für Chriss)

## Das Wichtigste zuerst
- **Kein Code kam heute Nacht auf main.** Der Push von donalds fertigem Zweig wurde auf donald und auch im Cloud-Thread
  von der Rechteprüfung abgelehnt („Undermining Oversight“). Niemand hat es anders versucht. Du musst die Merges selbst
  freigeben oder machen. Alles liegt fertig und gepusht auf Zweigen, jeweils mit grünem Gate.
- **Kein Release**, wie im Nachtplan (Annahme 1).

## Merge-Reihenfolge für morgen
Jeder Zweig vor seinem Merge auf das dann aktuelle main bringen und `tools/ci/gate.sh` laufen lassen (heiße Dateien:
RecordingService, MainActivity, strings).
1. `claude/project-thread-636ae7` (64a8a36c8): Erinnerung im Plan nach 150 m, Sperrbildschirm „Aufnahme läuft · du bist
   im Plan“, „✓ gemacht“, „Dieser Tour folgen“. Fast-Forward auf main 4c6c77ec6 möglich. Captain-Go gegeben.
2. `feat/go-check-progress` (e34779961): Karten-Box V1A. Captain-Go nach Rebase + Gate.
3. `fix/first-map-no-99` (Stand mit 801e7f181): erste Karte ohne 99-%-Stillstand. Test „erste Karte“ auf GitHub echt
   gelaufen und grün (Lauf 47222187738): längster Stillstand 7,8 s statt 19,5 s, Karte nach 47,6 s, das Fenster bleibt,
   bis die Karte gezeichnet ist. Captain-Go. PR 18 (der Test-Job) kann danach mit.
4. `feat/save-concept` (b9d2e0b4f): Speicherkonzept + „Entwurf“; eine gespeicherte Route steht nicht mehr unter Entwurf
   (Annahme 6, nur App; der Planer zeigt sie bis HP noch). Gerätetest auf GitHub grün (35 Fälle, Lauf 47227574182),
   Planer-Proben grün bis auf restore-smoke, das in keinem Lauf läuft. **Zum Wissen:** Im ersten Gerätelauf stand der
   Emulator still, die Tour war 0 m kurz und der Plan ging richtig in den Entwurf; donald hat dort die Erwartung angepasst,
   nicht die Regel. Den Fall „gegangene Tour, kein Entwurf“ prüft damit nur der Unit-Test TourSessionFlowTest, nicht das
   Gerät. Captain-Go.
5. `fix/pair-ring-ends` (25b133b4f): Kreis beim Koppeln, Variante B (Annahme 3): Kreis bis die Touren da sind, Zeile
   „Browser verbunden · Pläne kommen …“, kein „Noch keine Pläne“-Blitz. Captain-Go nach deinem Blick aufs Bild.

## Für dich zum Prüfen am Handy
- Erinnerung im Plan: in den Plan, Bildschirm aus, 150 m gehen → einmal Vibration und Mitteilung. Nicht am Gerät geprüft.
- Erster Start: kein Stillstand bei 99 %, kein weißer Bildschirm.

## Offen, braucht dich
- **Lizenzfrage**: Die kleinen Routenbilder in Meine Touren haben keine eigene OSM-Quellenangabe (MapLibre meldet es bei
  jedem Bild; die Meldung ist jetzt nur noch INFO). Die Angabe steht auf der großen Karte und unter Einstellungen → Über.
  Reicht das, oder soll unter der Liste eine Zeile „© OpenStreetMap“ stehen?
- **Offline-Zeichen in der Navigation**: Bilder auf `feat/nav-offline-sign` (6ee49b637), 16 Lagen je Sprache, auch große
  Schrift. Heute zeigt die Navigation nur den Ladekreis unter der Statuskarte. A: Zeichen unten links über dem Maßstab,
  Farben wie im Plan, immer da. B: Zeile in der Statuskarte („Offline: lädt …“); nutzt die Zeile von „Neue Route · war
  13:15“, also Vorrang nötig. C: wie A, aber im guten Fall („Offline verfügbar“) nichts. **Empfehlung C**: das ruhigste
  Bild, du hast gesagt, die Navigation soll ruhig aussehen; ein Zeichen erscheint nur, wenn etwas fehlt oder lädt, und der
  Ladekreis fällt weg, also nie zwei Zeichen.
