-- The untagged child buffer may lack an app frame token. Locate the actual
-- SurfaceFlinger commit containing its latch and use the linked display end.
WITH sf AS (
 SELECT s.ts,s.dur,s.name
 FROM slice s JOIN thread_track r ON r.id=s.track_id JOIN thread t USING(utid)
 WHERE t.name='surfaceflinger' AND
 (s.name GLOB 'commit [0-9]*' OR s.name GLOB 'latchBuffer *TurnLabSheet*'
 OR s.name GLOB 'latchBuffer *lab.turn/lab.turn.Main*')
), latches AS (
 SELECT l.ts, l.name, cast(substr(c.name,8) as integer) display_id
 FROM sf c JOIN sf l ON l.ts between c.ts and c.ts+c.dur
 WHERE c.name GLOB 'commit [0-9]*' AND l.name GLOB 'latchBuffer *'
)
SELECT to_monotonic(l.ts) latch,l.display_id,
 CASE WHEN l.name GLOB '*TurnLabSheet*' THEN 'sheet' ELSE 'root' END layer,
 a.surface_frame_token token,to_monotonic(d.ts+d.dur) shown,d.present_type presentation,
 a.jank_type jank
FROM latches l LEFT JOIN actual_frame_timeline_slice d ON d.display_frame_token=l.display_id
 AND d.surface_frame_token IS NULL AND d.dur>0
LEFT JOIN actual_frame_timeline_slice a ON a.display_frame_token=l.display_id
 AND a.surface_frame_token IS NOT NULL AND
 ((l.name GLOB '*TurnLabSheet*' AND a.layer_name GLOB '*TurnLabSheet*')
 OR (l.name NOT GLOB '*TurnLabSheet*' AND a.layer_name GLOB '*lab.turn/lab.turn.Main*'))
ORDER BY latch;
