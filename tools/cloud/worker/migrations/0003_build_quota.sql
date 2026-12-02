-- New map areas (first builds) per IP and UTC day (queue.js requestCells, NEW_CELLS_PER_IP_DAY). The key is the
-- daily salted hash of api.js ipKey – no plain IP; rows older than yesterday go with the cron housekeeping.
CREATE TABLE IF NOT EXISTS buildquota (
  key    TEXT    NOT NULL,
  day    INTEGER NOT NULL,             -- floor(ms / 86 400 000), UTC day
  count  INTEGER NOT NULL,
  PRIMARY KEY (key, day)
);
