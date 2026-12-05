# → [laptop] (donald 2026-12-02, captain go, HP off)

- → [laptop] (donald 2026-12-02, captain go, HP off): web/ changed for the 429 limits – `web/host/src/maps.js` MAX_STATUS_IDS 40 (requests stay 12), `web/app/src/areas.ts` polls status in chunks of 40. No control changed, parity.json untouched. Doorman 429 carries code rate/queue/ip-day. Parity (owner 2026-12-02 1B/2B/3A): app CellApi.busyText = planner areas.ts busyText, texts maps_err_pause / _quota_day / _queue_full; maps_err_busy gone.
