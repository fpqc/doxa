-- Correlate SurfaceFlinger checks by the app token, and latches by
-- the linked display commit. Keep monotonic timestamps for events.csv.
WITH s AS (
 SELECT s.id,s.ts,s.dur,s.name,t.name AS thread,p.name AS proc
 FROM slice s JOIN thread_track tt ON tt.id=s.track_id JOIN thread t USING(utid)
 JOIN process p USING(upid)
 WHERE (p.name='lab.turn' AND (s.name='Choreographer#scheduleVsyncLocked'
    OR s.name GLOB 'Choreographer#doFrame *' OR s.name GLOB 'Choreographer#onVsync *'
   ))
 OR (t.name='surfaceflinger' AND (s.name GLOB 'frameIsEarly vsyncId: *'
    OR s.name GLOB 'latchBuffer *lab.turn*' OR s.name GLOB 'commit [0-9]*'
    OR s.name='onCommitNotComposited'))
)
SELECT to_monotonic(ts) AS ns,dur,name FROM s
UNION ALL
SELECT to_monotonic(st.ts),st.dur,'state '||st.state
FROM thread_state st JOIN thread t USING(utid) JOIN process p USING(upid)
WHERE p.name='lab.turn' AND t.tid=p.pid AND st.dur>0
ORDER BY ns;
