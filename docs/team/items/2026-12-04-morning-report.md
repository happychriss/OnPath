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
4. `feat/save-concept` (1e262a6cb …): Speicherkonzept + „Entwurf“. Go erst nach Gerätetest auf GitHub und Planer-Proben.
5. `fix/pair-ring-ends` (25b133b4f): Kreis beim Koppeln, Variante B (Annahme 3): Kreis bis die Touren da sind, Zeile
   „Browser verbunden · Pläne kommen …“, kein „Noch keine Pläne“-Blitz. Captain-Go nach deinem Blick aufs Bild.

## Für dich zum Prüfen am Handy
- Erinnerung im Plan: in den Plan, Bildschirm aus, 150 m gehen → einmal Vibration und Mitteilung. Nicht am Gerät geprüft.
- Erster Start: kein Stillstand bei 99 %, kein weißer Bildschirm.

## Offen, braucht dich
- **Lizenzfrage**: Die kleinen Routenbilder in Meine Touren haben keine eigene OSM-Quellenangabe (MapLibre meldet es bei
  jedem Bild; die Meldung ist jetzt nur noch INFO). Die Angabe steht auf der großen Karte und unter Einstellungen → Über.
  Reicht das, oder soll unter der Liste eine Zeile „© OpenStreetMap“ stehen?
- Offline-Zeichen in der Navigation: Bilder zur Wahl.
