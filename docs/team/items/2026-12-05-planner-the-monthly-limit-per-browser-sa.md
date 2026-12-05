# Planner: the monthly limit per browser says „for today … try again tomorrow“

- [ ] **Planner: the monthly limit per browser says „for today … try again tomorrow“** (HP 05.12.): at browserMonth 60 (period „month“) `web/app/src/areas.ts` quotaLine falls back to web_maps_quota (`strings_web.xml` DE :78, EN :86); it only goes on at the first of the month. The host already sends retry_at. Needs one sentence → owner's wording.
