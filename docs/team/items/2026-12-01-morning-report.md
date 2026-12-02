# Morgenbericht 01.12.2026 (Captain, Stand 03:50 UTC)

## Kurz
**0.18.16 ist veröffentlicht** (Tag `v0.18.16` auf 19b862185, 03:30 UTC, 04:30 lokal). Der Planer läuft auf demselben
Stand. Tests 5640 ohne Rot, Gerätelauf 121 ohne Rot (4 nicht gelaufen), Rundgang 18 ohne Rot, `release_check.sh` GO.
Das Pixel 8 wurde nicht angefasst, das Pixel 7 hat den Teststand.

## Im Release
- Erster Start ohne Willkommensseite, gleich der erste fehlende Schritt (9e9b50542).
- Browser verbinden aus „Meine Touren“ landet wieder dort, die Liste frischt auf; die Browserzeile bleibt, wenn ein
  Filter alle Touren ausblendet (01bac2bfc).
- „Im Hintergrund laden“ im Kartenfenster, Zeichen oben rechts orange / 10 s grün / grau, Tipp auf Orange zeigt den
  Fortschritt mit „OK“; keine Pille vor dem Kartenfenster, wenn eine Karte fehlt (aa751ae1f). Planer zieht mit dem
  Fenster und dem Knopf nach (5f4834ff9); das Zeichen oben rechts gibt es nur in der App.

## Nicht auf einem Gerät gesehen
Grün und Grau nach dem Laden; die erste Karte in einer Gegend, die der Server erst bauen muss; das Update auf dem
Pixel 8. Die englischen Texte sind ungelesen.

## Abweichungen vom Nachtprogramm
- **App-Aufräumen ist nicht im Release.** Der fertige Stand `chore/cleanup-app` c98b8ae7c (44 Dateien, 257 Zeilen
  weg, nur toter Code, 18 ungenutzte Texte, Kommentare) wurde von der Rechteprüfung abgelehnt. Niemand hat die
  Sperre umgangen. Braucht ein Wort des Owners, dann 0.18.17.
- **Reihenfolge:** Release vor Website, damit die Website nichts beschreibt, was man noch nicht laden kann.
  Entscheidung des Captains; der Auftrag ließ sich auch andersherum lesen.
- Ein Unit-Lauf war einmal rot (Robolectric konnte sein Android-Jar nicht laden, kein Testergebnis); einmal
  unverändert wiederholt, grün. Diese Fehlerart beseitigt PR 29, der wartet.
- Bilderlauf „nach jedem Release“ für 0.18.16 nicht gestartet (Token). Die Website hat die Bilder von aa751ae1f.

## Zwei Auffälligkeiten in den neuen Bildern (im Release)
- Nach dem Koppeln aus „Meine Touren“ liegt der Wartekreis über der Browserzeile und verdeckt teils den ersten
  Tournamen, höchstens 30 s (`justPairedWithTours`).
- Erster Start bei großer Schrift: „Continue“ ist angeschnitten, die Seite rollt, die Knöpfe sind erreichbar.

## VISION gegen den Code
Ganzer Text: `2026-12-01-vision-against-code.md` (25 Punkte, nur gelesen; Navigation und Aufzeichnung nur
stichprobenhaft). Klare Widersprüche:
1. Routing-Daten älter als 35 Tage: der offene Plan wird ungefragt neu gerechnet, die Linie kann sich ändern
   (VISION: „A new route comes only after asking“).
2. Anderes „Markierten Wegen folgen“ an einem Tag einer Reise: Speichern setzt die Linie in die Reise, die ihre
   eigene Stufe behält.
3. Geänderte Aktivität, T-Stufe oder Stufe eines gespeicherten Plans zeigt weiter „Gespeichert“.
4. `settings_sum_pace`: DE „lernt bei jeder Tour“, EN „learns during each tour“; der Code merkt sich nichts über
   Touren hinweg.
5. Name und Adresse eines Orts aus Google Maps bleiben am Marker; die VISION kennt keine Ausnahme.
6. „Standort und Touren bleiben auf deinem Handy“ stimmt nicht mehr nach Koppeln, Standort teilen, Karte laden.
7. Update-Text sagt „Fortsetzen“, die Meldung sagt „Weiter“.
8. „Welchen Tag möchtest du fahren?“ und „Weiterfahren“ auch für Wanderer.
9. Bekannt: alter Plan ohne Stufe, Tageszeiten 30 min am Handy gegen 35 min im Planer.
Dazu 16 Punkte, die reiben (Ansichtssache), und fünf Stellen, die die VISION besonders gut treffen.

## Nicht gelöscht (braucht dein Wort oder eine Entscheidung)
`RouteRequests`, `linkUp` / `linkDown`, `recalcRow` (F-PLAN-26), `routingSpot`, `WebSign`, `openInAppIntent`,
`planChainProbe`, `nav_continue`, sechs ungesehene Smokes, die Pins, die zwei Regeln für das Browser-Problem, die
Datumsmuster, **alle Zweige** (HPs 16 und donalds Liste; `web-spike` bleibt). Listen: `2026-12-01-cleanup-app.md`,
`2026-12-01-cleanup-web.md`.

## Offen für den Owner
1. `chore/cleanup-app` auf main: ja oder nein.
2. Punkt 6 oben: der Einstiegssatz ist von dir (30.11. 21:41) und nach der VISION zu absolut.
3. Englische Texte lesen; alter Plan ohne Stufe; „Meine Touren“ auch im Planer; Zeichen für Hintergrundladen im
   Planer; PR 29 und PR 30; Kartenschlüssel als GitHub-Secret; Zweige löschen; Bilderlauf 0.18.16.
