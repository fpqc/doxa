WITH ui AS (SELECT t.utid FROM thread t JOIN process p USING(upid) WHERE p.name='lab.turn' AND p.pid=t.tid)
SELECT to_monotonic(s.ts) ns,s.dur,'run' what,s.cpu core FROM sched s JOIN ui USING(utid) WHERE s.dur>0
UNION ALL
SELECT to_monotonic(c.ts), c.value, 'freq', f.cpu FROM counter c JOIN cpu_counter_track f ON f.id=c.track_id WHERE f.name='cpufreq'
UNION ALL
SELECT to_monotonic(s.ts),s.dur, s.name,-1 FROM slice s JOIN thread_track t ON t.id=s.track_id JOIN thread h USING(utid) JOIN process p USING(upid) WHERE p.name='lab.turn' AND s.name GLOB '*JIT compil*'
ORDER BY ns
