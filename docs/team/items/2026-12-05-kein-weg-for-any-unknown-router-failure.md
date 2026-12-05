# „kein Weg“ for any unknown router failure

- **„kein Weg“ for any unknown router failure** (HP 05.12., read in the BRouter jar + BRouterEngine.kt): real no-route answers are a short fixed list („no track found“, „island detected“, „…-position not mapped“); but any other exception goes through `describeError` else-branch (BRouterEngine.kt:174–178, :478–480) to a „kein Weg“ text with Kind.OTHER → `isNoRoute` → the leg is locked, e.g. on a broken rd5 file. Proposal: positive list, everything else = „nicht berechnet“ + retry. Routing change → needs the owner (question queued). Open.
