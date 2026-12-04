# Morgenbericht 03.12.2026 (Captain, Stand 00:35 UTC)

## Kurz
**0.18.17 ist veröffentlicht** (Tag `v0.18.17` auf 74863118e, 00:12 UTC, 01:12 lokal). **Die Website ist live** auf dem
Stand 0.18.17 (onpath.earth 3d4ac10). Unit-Tests 2221 / 2257 / 1173 ohne Rot, Gerätelauf 121 (zehn rote waren ein
Test-Pin auf Schema 12, korrigiert, Klasse danach 13 von 13), Rundgang 18 von 18, `release_check.sh` GO.
Das Pixel 8 wurde nicht angefasst.

## Im Release
- Geänderte Aktivität, Schwierigkeit oder Wegewahl = nicht gespeichert. Am Tag einer Reise: eigene Tour, Hinweis
  „Andere Wegewahl nur für diesen Tag – wird als eigene Tour gespeichert. Die ganze Reise änderst du im Planer.“
- Tageszeiten wie im Planer (Schema 13: Wegeigenschaften werden mitgespeichert). Ältere Touren zeigen die alte Zeit,
  bis sie neu gespeichert sind.
- Kartenserver: Status zählt getrennt (120/min), Tageskontingent für Bau-Aufträge, Planer fragt 40 Gebiete und nur
  wartende; deine Meldungen 1B, 2B, 3A.
- Texte: neuer Standortsatz, „Welchen Tag möchtest du öffnen?“, „Weiter“, „passt sich unterwegs an“.
- Nach dem Koppeln dreht der Kreis in der Browserzeile; große Schrift: Knöpfe beim ersten Start lesbar.
- Aufräumen (257 Zeilen), PR 29 und PR 30 gemergt; das Gate prüft jetzt auch die Parität.

## Bitte ansehen
1. **Update auf dem Pixel 8**: Die Datenbank wird auf Schema 13 gehoben. Geprüft auf dem Emulator (34 Touren,
   11 610 Punkte gleich), nicht auf einem Handy.
2. **Website live** ansehen, vor allem Startseite „Sicherheit“ und /de/hilfe/route-planen/. Keine Rolle konnte die
   Live-Seite aufrufen.
3. **Die Annahmen der Nacht**: `2026-12-03-night-assumptions.md`, 14 Zeilen, jede leicht zu ändern.
4. **Englische Texte**, alle neuen seit 0.18.15, weiter ungelesen.

## Offen, braucht dich
- **Balken steht beim ersten Start bis 20 s auf 99 %**, während die Karte eingebaut wird (Test auf GitHub belegt es,
  PR 18 bleibt rot). Vorschlag: eigener Schritt „Karte wird eingebaut“ mit Fortschritt je Schicht. Das Wort wählst du.
- `nav_notif_paused_in_plan` („Weiterfahren“): „tippen zum Weiter“ ist kein Deutsch, braucht deinen Satz.
- Wanderer „fahren“ noch in: „✓ gefahren 2.12.“, „Tour nachfahren“.
- Die Datenschutzseite der App hat einen anderen Standortsatz als der erste Start.
- „Etwas ist schiefgegangen“ beim Bilderlauf: kein Fehler beim Teilen; die Meldung kam von einem absichtlich falschen
  GPX-Import des Bild-Helfers (file://, keine Leserechte).
- **Neu, Kartenbau:** auf dem Emulator zweimal „g000020 unreadable“ – eine leere JSON-Datei beim Einbau einer Karte;
  die App nahm die ältere Fassung, nichts ging verloren. Ursache nicht untersucht.
- **Planer ausgeliefert**: Build 74863118e0ee, alle Jobs grün. Der Rauchtest am Live-Planer wurde übersprungen (das
  Access-Token fehlt): belegt ist, dass der neue Stand draußen ist, nicht, dass er dort läuft. Bitte einmal öffnen.
- 145 Zweige stehen noch; 69 gemergte hast du selbst gelöscht. Die Rollen dürfen nicht löschen.
- Echter Kartenserver: unberührt. Alle Tester hängen am Test-Kartenserver, weil das Release die Debug-Variante ist.

## Für HP, wenn er wieder läuft
Zeichen fürs Hintergrundladen im Planer; Stufe ändert im Planer die ganze Reise; `savedPlanChanged` zählt Aktivität
und T-Stufe; alter Koppel-Text „☰ → Mit Browser verbinden“ im Planer (danach neues Bild C02); die fünf
Paritätszeilen vom 27.11.; Bilder B15 und C06.

## Fehler der Nacht, damit du sie kennst
- Ich habe dir das Pixel 8 fälschlich als „Debug-Build statt Release“ gemeldet; das Release ist die Debug-Variante.
- Ein Cloud-Thread hat drei Dinge auf main gebracht, bevor du gefragt warst; danach hast du es auf der Karte erlaubt.
- main war zweimal rot bei „Web planner“, weil das Gate die Parität nicht prüfte. Die Lücke ist geschlossen.
