-- Use the same PID for all slices. Work on other threads may overlap UI work.
with app as (
select h.utid,h.name thread, s.ts,s.dur,s.name from slice s
join thread_track t on t.id=s.track_id join thread h using(utid)
join process p using(upid) where p.name='lab.turn'
), runs as (
select cast(str_split(name,' ',1) as int) turn,ts start from app where name glob 'TL * command *'
), cpu as (
select c.ts,c.value,cpu,t.name from counter c join cpu_counter_track t on t.id=c.track_id
where t.name in ('cpufreq','cpuidle')
), spans as (
select turn,start,x.ts,x.dur,x.thread,x.name,
(select cpu from sched where sched.utid=x.utid and sched.ts<=x.ts and sched.ts+max(sched.dur,1)>x.ts limit 1) core
from runs join app x on x.ts between start-30000000 and start+850000000
where x.name glob 'TL *' or x.name glob 'DrawFrames *' or x.name glob 'waiting for GPU completion*'
or x.name glob 'JIT compiling*' or x.name glob '*GC*' or x.name glob 'dispatchInputEvent*'
or x.name glob 'AndroidOwner:*' or x.name glob 'Compose:*' or x.name glob 'Choreographer#doFrame*'
or x.name glob 'binder transaction*' or x.name in ('traversal','queueBuffer','QueueSubmit')
)
select turn,(ts-start)/1e6 elapsed,dur/1e6 ms,thread,name,core,
(select value/1000 from cpu where cpu=core and cpu.ts<=spans.ts and name='cpufreq' order by ts desc limit 1) mhz,
(select (spans.ts-cpu.ts)/1e6 from cpu where cpu=core and cpu.ts<=spans.ts and name='cpuidle' and value in (-1,4294967295) order by ts desc limit 1) since_idle_exit
from spans order by turn,ts;
