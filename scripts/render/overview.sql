WITH markers AS (
 SELECT ts, name, lead(ts) over (order by ts) AS next_ts
 FROM slice WHERE name IN ('CC.enterOverview','CC.exitOverview')
), commits AS (
 SELECT ts,name FROM slice WHERE name IN ('CC.overviewWindowCommitted','CC.readerWindowCommitted')
), timeline AS (
 SELECT a.ts AS started,d.ts+d.dur AS presented, a.jank_severity_type AS jank,
   a.display_frame_token AS display_id
 FROM actual_frame_timeline_slice a JOIN actual_frame_timeline_slice d
 ON d.display_frame_token=a.display_frame_token AND d.surface_frame_token IS NULL
 AND d.dur>0 WHERE a.layer_name LIKE '%io.github.fpqc.doxa.fast/%'
 AND a.present_type NOT LIKE '%Dropped%' AND d.present_type NOT LIKE '%Dropped%'
)
SELECT m.ts,m.name,(SELECT end_ts FROM trace_bounds)-m.ts AS remaining_ns,
 (SELECT min((c.ts-m.ts)/1e6) FROM commits c WHERE c.ts>=m.ts
 AND c.ts < min(m.ts+300000000,coalesce(m.next_ts,m.ts+300000000))
 AND c.name=CASE m.name WHEN 'CC.enterOverview' THEN 'CC.overviewWindowCommitted' ELSE 'CC.readerWindowCommitted' END) AS commit_ms,
 count(distinct t.display_id) AS displays,
 min((t.presented-m.ts)/1e6) AS first_window_ms,
 count(distinct CASE WHEN t.jank IN ('Full','Partial') THEN t.display_id END) AS window_jank
FROM markers m LEFT JOIN timeline t ON t.started>=m.ts AND t.presented<m.ts+300000000
GROUP BY m.ts,m.name ORDER BY m.ts
