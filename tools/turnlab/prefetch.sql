SELECT to_monotonic(s.ts) AS start_ns,s.dur AS duration_ns,s.name
FROM slice s JOIN thread_track r ON r.id=s.track_id JOIN thread t USING(utid)
 JOIN process p USING(upid)
WHERE p.name='lab.turn' AND t.tid=p.pid AND s.name GLOB 'compose:lazy:prefetch:*'
ORDER BY s.ts;
