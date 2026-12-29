-- Surface token is the app vsync ID. Use the end of the linked display frame.
select a.surface_frame_token vid,a.display_frame_token display_id,
       to_monotonic(d.ts+d.dur) shown,to_monotonic(e.ts+e.dur) predicted,
       to_monotonic(d.ts) sf_start,to_monotonic(v.ts+v.dur) sf_expected,
       a.present_type app,d.present_type display,a.jank_type jank
from actual_frame_timeline_slice a
join actual_frame_timeline_slice d on d.display_frame_token=a.display_frame_token
 and d.surface_frame_token is null and d.dur>0
left join expected_frame_timeline_slice e on e.surface_frame_token=a.surface_frame_token and e.upid=a.upid
left join expected_frame_timeline_slice v on v.display_frame_token=d.display_frame_token and v.surface_frame_token is null
where a.layer_name like '%lab.turn/%' and a.present_type not like '%Dropped%';
