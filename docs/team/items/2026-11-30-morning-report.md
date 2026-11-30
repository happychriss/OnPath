# Morgenbericht 30.11.2026 (Captain, Stand 05:20 UTC)

## Kurz
Kein Release-Kandidat. Auf `main` ist alles, was bis 01:30 UTC gemergt wurde, mit erzwungenen Tests grün
(core 2229, state 1138, app 2175, 0 rot). Danach wurde jeder Push von donald von der Rechteprüfung abgelehnt,
trotz Nachtregel. Niemand hat die Sperre umgangen. Fünf fertige Stände und drei Pull Requests warten deshalb auf
das Wort des Owners. Kein Planer-Deploy, nichts gelöscht.

## Erledigt und auf main
- Punkt 1 (a36b009f6): „Zu weit“-Box auch bei WLAN-Position; Ansage „Gleich zweimal leicht links.“; erste Karte
  schon mit ungefährem Standort (bis 2,5 km).
- Punkt 3 (c20103e60): der allererste Ort baut immer die Detailkarte, das Fenster steht vorn.
- Punkt 4 (982f25977): Prüfung vor dem Losgehen mit dem ganzen Rand; eine Box „Es sind noch nicht alle Karten für
  die Route geladen.“ mit gelbem „Los geht's“ und Warnzeichen; Frage ab 300 MB; auch für eine verfolgte Tour;
  die Grenze von 30 Gebieten ist weg.
- Testfix MapAreaNetworkLostFlowTest (55c472735); Planer-Smoke „Rundtouren vorschlagen“ (17f9c813b);
  Paritätszeilen dazu (43af56538, ec39c7da0).

## Fertig, aber nicht auf main (Push abgelehnt)
Reihenfolge für den Morgen:
1. PR 28 (c826b799f): das Gate übersprang `:state:test` und `:core:test` bei reinen App-Änderungen. Checks grün,
   vom Captain gegengelesen. Auf dem PR lief nur „Web planner“; Beleg für den Rest sind Gate und erzwungene Läufe.
2. `fix/unit-flakes` 71b0499b2: Wettlauf im PoiTilesRebuildTest. Drei GitHub-Läufe: der Test dreimal ohne Rot;
   Lauf 3 insgesamt rot wegen Netz (Maven Central 429), kein Codefehler.
3. Planformat ea71984d2 (`laptop/plan-format-merge`, App und Planer in einem Commit): „Markierten Wegen folgen“
   und offene Tagesenden reisen mit. Echter Lauf auf dem Pixel 7: 605 km, Tag 4 mit 21,6 km, alle 7 offenen
   Enden. Danach Planer-Deploy durch HP.
4. Warten: `feat/wait-forms-main` fa40fd26f, danach `laptop/wait-forms` aab48c9a2.
5. `fix/pixel7-on-wait` 66190f3bc: Funde A bis D vom Pixel 7 (Abbrechen lädt weiter, einzelne Kachel = Warnung
   statt Box, „Später“ übersteht den Neustart, zwei Pillen) und Testfixe. Gerätetests: CorePlan 13, NoStaleDownloads 1,
   MultiDayTour 1, PhoneSetup 1, alle grün, keiner übersprungen.

Neu in der Nacht, nur als Pull Request, nicht dringend:
- PR 29 (2d825bf22, `app/build.gradle.kts`): Robolectric-Jar kommt über Gradle, nichts mehr zur Laufzeit aus dem Netz.
- PR 30 (3c7b9dc4a, `unit.yml`): eigener Abhängigkeits-Cache für „Unit tests“ mit der schon benutzten Cache-Action.
  Füll-Lauf 22 Jars, danach drei Läufe mit 0 geladenen Jars, alle grün. Grenzen: der erste Lauf nach einer
  Änderung der Abhängigkeiten holt weiter aus dem Netz; ein Eintrag hat 973 MB, das Repo liegt bei 9,4 von 10 GB
  Cache, GitHub verdrängt dann alte Einträge. PR 29 ändert den Schlüssel von PR 30, danach füllt ein Lauf neu.

## Release-Kandidat bereit? Nein
- Das Planformat ist nicht auf main.
- Fund D (Box statt Warnung bei einer fehlenden Kachel) ist auf dem Gerät nicht nachgestellt, nur im Test.
- Erste Karte und erster Ort haben keinen Gerätebeleg: FirstMapDownloadE2ETest lief auf GitHub nie (kein
  Kartenschlüssel, wurde als bestanden gezählt). Der Zähler ist im Fix-Branch berichtigt.
- „Unit tests“ auf GitHub wackelt auf main, bis `fix/unit-flakes` und PR 30 drin sind.
- In den Release-Läufen 0.18.13 und 0.18.14 waren vier Gerätetests übersprungen.
- Die Näherungssperre (Variante C, 23e943ea1) bleibt „offen, nicht bestätigt“ bis zum Live-Test des Owners.

## Berichtigungen der Nacht
- „Grün“ galt dreimal nicht: FirstMapDownload übersprungen; `feat/wait-forms-main` 2a7b7b6d1 allein rot (Gate-Lücke);
  GitHub-Unit-Lauf rot durch Netz. Alles steht mit Zeit auf dem Board.
- Vom Schema 12 gibt es ein Zurück: das Herabstufen auf 11 behält die Daten (im Emulator geprüft).

## Antworten der Nacht
Siehe `2026-11-30-night-answers.md` (Kartenladen, sieben Antworten). Zu bestätigen sind dort die „Hälfte“ und das
Wort „Abbrechen“.

## Was das Wort des Owners braucht
Merges: PR 28; `fix/unit-flakes`; Planformat; Warten; A bis D mit Testfixen; PR 29 und PR 30.

Bestätigungen:
- Knopf „Route korrigieren“ wird „Abbrechen“.
- Dieselbe Route leicht geändert: keine neue Frage, solange mindestens die Hälfte des Korridors gleich ist.
- Frage ab 300 MB: „Karten für die Tour laden?“ / „Ohne Karten geht die Tour unterwegs nicht offline. Etwa … MB.“ /
  Später / Laden.
- Englische Texte: „Not all maps for this route are loaded yet.“, „Now bear left twice.“
- Satz in der Warte-Box: a) „Für die neue Route fehlen noch Karten.“ oder b) „Die Route hat sich geändert. Dafür
  fehlen noch Karten.“
- An Bildern: Planer ohne Zeichen für das Laden im Hintergrund; Wörter neben der Warte-Pille (Bild 08); die Box
  verdeckt die Übersichts-Pille (Bild 11 und 16); der Karten-Block (Offline-Stand, Hinweis, Maßstab).

Entscheidungen:
- Kartenschlüssel als GitHub-Secret für FirstMapDownloadE2ETest, oder den Emulator freigeben (er hält den Testbau
  mit Schema 12).
- Kachelfehler an MapLibre melden, ja oder nein.
- Überfällige Branches löschen: `laptop/no-routing-note`, `no-restore-ask`, `poi-zoom-13`, `open-ends`,
  `plan-trails-parity`.
- Release-Notiz: neues Planformat; Ortsdaten werden nach dem Update einmal neu gebaut (etwa 2 Minuten).

## Geräte
Pixel 7: hält den lokalen Testbau 979d33725 (Schema 12), einen offenen Testplan und Testentwürfe im Papierkorb;
für die neue Kennung einer Test-Reise ging eine Löschnotiz hinaus. Die 31 Einträge des Owners sind unverändert,
vier Sicherungen liegen auf donald. Pixel 8: nicht berührt.

Nach dem Planer-Deploy muss eine vorhandene Mehrtagestour einmal im Planer gespeichert werden, damit die offenen
Tagesenden mitreisen. Beim Update von 0.18.11 gleicht sich Zuhause einmal als Favorit ab.

## Wer woran
Alle vier Rollen-Threads sind fertig und warten; die Sitzungen auf donald und HP sind offline. Vorschläge im
Backlog: Rundtour-Smoke regelmäßig in CI, Leseliste erzwingen, 7 übersprungene Unit-Tests, grobe Kachel.
