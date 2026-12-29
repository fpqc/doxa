"""Read tracing capability names through the shared queue on the Test launcher."""
from pathlib import Path

def sh(command):
    return phone.shell(command).decode().strip()

assert 'UserInfo{11:Test:' in sh('pm list users') and sh('am get-current-user')=='11'
assert 'mWakefulness=Awake' in sh('dumpsys power | grep mWakefulness=')
assert 'showing=true' not in sh('dumpsys window policy | grep showing=')
assert 'u11 com.google.android.apps.nexuslauncher/' in sh('dumpsys window | grep -m 1 mCurrentFocus')
phone.ready()
selected=('android.surfaceflinger.','linux.ftrace','linux.process_stats','gpu.','android.gpu.')
sources=[line for line in sh('perfetto --query').splitlines() if line.startswith(selected)]
data='\n'.join(sources+[sh('atrace --list_categories')])
(Path(__file__).parent/'build'/f'caps{phone.q.id}.txt').write_text(data)
print(data)
