create perfetto view main as
select s.ts,s.dur,s.name,s.utid from (
 select s.ts,s.dur,s.name,t.utid from slice s join thread_track t on t.id=s.track_id
 join thread h using(utid) join process p using(upid)
 where p.name='lab.turn' and h.tid=p.pid
) s;
create perfetto view turns as
select cast(str_split(c.name,' ',1) as int) id,c.ts a,min(b.ts) b,c.utid
from main c join main b on b.ts>c.ts and b.name glob 'TL * draw *'
 and str_split(b.name,' ',3)!='0'
where c.name glob 'TL * command *' group by c.ts;
with states as (
select turns.id,state,cpu,max(ts,a) t,min(ts+dur,b)-max(ts,a) dt
from turns join thread_state using(utid) where ts<b and ts+dur>a
), work as (
select id,sum(iif(state='Running',dt,0)) running,sum(iif(state glob 'R*' and state!='Running',dt,0)) ready,
sum(iif(state='S',dt,0)) sleeping,sum(iif(state glob 'D*',dt,0)) blocked,
group_concat(cpu) cores from states group by id
)
select id,(b-a)/1e6 draw,running/1e6 running,ready/1e6 runnable,sleeping/1e6 sleep,blocked/1e6 blocked,cores,
sum(iif(name='AndroidOwner:measureAndLayout',dur,0))/1e6 layout,
sum(iif(name='Compose:recompose',dur,0))/1e6 compose,
sum(iif(name='Compose:applyChanges',dur,0))/1e6 apply_ms,
sum(iif(name='AndroidOwner:onTouch',dur,0))/1e6 touch_after_command
from turns join work using(id) join main using(utid)
where ts>=a and ts+dur<=b group by id order by id;
