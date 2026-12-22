-- Export only lab UI slices. A separate sweep assigns exclusive time to the deepest named stage.
WITH ui AS (
 SELECT h.utid FROM thread h JOIN process p USING(upid)
 WHERE p.name='lab.turn' AND h.tid=p.pid
)
SELECT s.ts,s.dur,s.depth,s.name FROM slice s JOIN thread_track t ON t.id=s.track_id JOIN ui USING(utid)
WHERE s.name GLOB 'TL *' OR s.name GLOB 'TLF *' OR s.name GLOB 'AndroidOwner:*'
 OR s.name GLOB 'Compose:*' OR s.name GLOB 'compose:*'
UNION ALL
SELECT ts,dur,-1,state FROM thread_state JOIN ui USING(utid) WHERE dur>0
ORDER BY ts;
