# „In OnPath öffnen“ for app 0.18.12 (filter „/“) and newer apps (filter „/p“) – laptop 2026-11-28

Technique (web/app/src/plans.ts `openAppStep`): a chain of Android intents, each with `package=com.onpath.app` and a
`S.browser_fallback_url` back to this page. Chrome opens the fallback when no activity of the package resolves the intent.
1. no `openapp` param: intent on `https://plan.onpath.earth/#pair=…` (0.18.12's App Link path „/“) – one tap as before;
   fallback = this page with `openapp=p`.
2. `openapp=p`: the same card, its button = intent on `/p/#pair=…` (new apps); fallback = `openapp=none`.
3. `openapp=none`: no button (it would do nothing), the existing in-app way line stays („Oder in der App: ☰ → Mit
   Browser verbinden, dann den Code scannen.“). No new wording.

Cost: a new app (filter `/p` only) needs a second tap on the same card. **Once 0.18.12 is replaced, swap the chain
order (/p/ first, „/“ second)** in `openAppStep` and in `pairphone-smoke.mjs`.

Plan links (#p=, old `/` or new `/p/`) opened on a phone get the same card and chain (captain 2026-11-28): the plan
stays open behind the card, „Schließen“ keeps it in the browser, and at step 3 (no app) no card shows – the plan is
simply open in the browser. Existing texts only (web_openapp_title / _text, common_close).
Automated: `web/app/test/pairphone-smoke.mjs` checks the URL sequence (steps 1–3, DE/EN).

Manual check (Android phone, Chrome):
- with 0.18.12 installed: open a `#pair=` link in Chrome → tap „In OnPath öffnen“ → the app opens the pairing.
- with a new app (filter `/p` only): tap → the page reloads with the card again → tap → the app opens.
- without the app: tap → reload → tap → the card without button, the in-app way line stays; never a Play Store jump.
