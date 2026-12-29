-- Count only main-thread work and keep overlapping slice durations separate.
CREATE PERFETTO TABLE lab_main AS
 SELECT s.ts,s.dur,s.name FROM slice s JOIN thread_track t ON t.id=s.track_id
 JOIN thread h USING(utid) JOIN process p USING(upid)
 WHERE p.name='lab.turn' AND h.tid=p.pid
; WITH commands AS (
 SELECT cast(str_split(name,' ',1) AS int) turn,ts a FROM lab_main
 WHERE name GLOB 'TL * command *'
), windows AS (
 SELECT turn,a,min(ts) b FROM commands JOIN lab_main ON ts>=a AND ts<a+1000000000
 WHERE name GLOB 'TL * draw *' AND str_split(name,' ',3)!='0' AND turn>2
 GROUP BY turn,a
)
SELECT turn,round((b-a)/1e6,2) draw,
 round(sum(iif(ts<b AND name='AndroidOwner:measureAndLayout',dur,0))/1e6,3) layout,
 round(sum(iif(ts<b AND name='Compose:recompose',dur,0))/1e6,3) compose,
 round(sum(iif(ts<b AND name='Compose:applyChanges',dur,0))/1e6,3) apply_ms,
 round(sum(iif(ts<b AND name LIKE '%keepAroundItems%',dur,0))/1e6,3) keep,
 sum(ts<b AND name LIKE 'compose:lazy:prefetch:%') prefetch_before,
 sum(ts>=b AND name LIKE 'compose:lazy:prefetch:%') prefetch_after,
 round((min(iif(name LIKE 'compose:lazy:prefetch:%',ts,null))-a)/1e6,2) first_prefetch,
 round((min(iif(name='Compose:deactivate',ts,null))-a)/1e6,2) deactivate,
 group_concat(iif(name glob 'TL * create *',(cast(str_split(name,' ',3) AS int)%100)||'@'||round((ts-a)/1e6,2),null)) page_created_ms
FROM windows JOIN lab_main ON ts>=a AND ts<a+1000000000
GROUP BY turn ORDER BY turn;
