SELECT to_monotonic(s.ts) AS start_ns, s.dur AS duration_ns,
CASE WHEN t.tid=p.pid THEN 'ui' WHEN t.name='RenderThread' THEN 'rt' ELSE 'other' END AS kind
FROM sched s JOIN thread t USING(utid) JOIN process p USING(upid)
WHERE p.name='lab.turn' AND s.dur>0 ORDER BY s.ts;
