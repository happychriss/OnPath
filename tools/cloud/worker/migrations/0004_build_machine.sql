-- The ETA per machine size and with the real wait for a new extract (build-eta, captain 2026-12-05, measurements
-- M1–M3 in kartenbau-messungen.md). Additive: older rows keep NULL and count as "size unknown".
-- vCPUs of the job that built the cell (JOB_CPU)
ALTER TABLE builds ADD COLUMN cpu REAL;
-- seconds from the cell's start to its build: index, extract download or the wait for another job's download (lock)
ALTER TABLE builds ADD COLUMN source_s REAL;
