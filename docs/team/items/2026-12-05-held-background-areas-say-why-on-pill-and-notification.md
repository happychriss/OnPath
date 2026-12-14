# Held background areas: say why on the pill and the notification

- **Seen:** donald, 2026-12-05 22:05–22:09, Pixel 7 (main 5e2561505) and the TEST planner, route „Karasjok → Karasjok gamle kirke“ with 13 corridor areas held by the doorman (queued, wait „day“, retry_at 22:24:56Z).
- **Captain (2026-12-05 22:08):** the check passed (window sentence + right local time, finished areas load). These points belong to his open point 3 (the reason on the pill and the notification) – a job after 0.18.19.
- **App, without a tap:** only the orange pill „Offline: lädt …“ – it says „Offline“ although Wi-Fi is on, and „lädt“ although everything is paused. No window.
- **App, notification:** „Karte für deine Gegend wird geladen“ / „0 von 13 Kartenbereichen“ – no reason, no time.
- **App, after tapping the pill:** „Karten entlang der Route“ … „4 von 17 Kartenbereichen“ / „Kartenserver hat sein Tageslimit erreicht – weiter ab 23:24 Uhr. Fertige Karten laden weiter.“ – the window counts 17 areas, the notification 13.
- **Planner, same route:** nothing points to the held areas – no window, no pill, no text (parity).
- **Pictures (project library):** `tageslimit-echt-app-korridor.png`, `tageslimit-echt-app-korridor-3-pille-getippt.png`, `tageslimit-echt-planner-korridor.png`, `tageslimit-echt-app-fertig.png`.
- **Also with no network (half case g, 22:16, Wi-Fi off, no mobile service):** the pill still says „Offline: lädt …“, while the window says „Keine Internetverbindung – die Karte wird geladen, sobald du online bist.“ Loading resumed by itself when Wi-Fi came back. Pictures: `g-halb-1-wlan-aus.png`, `g-halb-2-wlan-an.png`.
- **Built 2026-12-14** (`fix/held-areas-say-why`), no new texts: `MapBackground.holding` says why nothing runs. The pill: „Karte wartet auf Server“ (the server's day limit, builds off) / „Karte wartet auf Netz“, it does not turn, a tap opens the window; a trip „Tag 1 bis 3 Karten geladen · wartet“. The notification: the same words as title, the window's sentence with the time below, no bar. As soon as one area really comes: „lädt …“ as before. The planner's sign for maps sent to the background says the same.
- **Left open:** (1) the planner shows nothing for a route's held areas (they load quietly there, by design) – captain / owner. (2) while areas load, the notification may count other areas than the window (13 / 17 seen): not looked into.
