-- Only main-thread running spans for the lab, annotated at dispatch.
WITH freq AS (
 SELECT c.ts, f.cpu, c.value FROM counter c
 JOIN cpu_counter_track f ON f.id=c.track_id WHERE f.name='cpufreq'
), ui AS (
 SELECT t.utid FROM thread t JOIN process p USING(upid)
 WHERE p.name='lab.turn' AND p.pid=t.tid
)
SELECT to_monotonic(s.ts) ns, s.dur, 'running' kind, s.cpu,
 (SELECT value/1000 FROM freq WHERE cpu=s.cpu AND ts<=s.ts ORDER BY ts DESC LIMIT 1) mhz
FROM sched s JOIN ui USING(utid) WHERE s.dur>0
UNION ALL
SELECT to_monotonic(s.ts),s.dur,s.name,-1,-1 FROM slice s
JOIN thread_track t ON t.id=s.track_id JOIN ui USING(utid)
WHERE s.name IN ('AndroidOwner:measureAndLayout','Compose:recompose','Compose:applyChanges')
ORDER BY ns;
