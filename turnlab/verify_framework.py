import zipfile,hashlib,pathlib
for name in ['original','stable']:
 f=pathlib.Path(__file__).resolve().parent / ('build/framework/'+name+'.apk')
 z=zipfile.ZipFile(f)
 print(name,hashlib.sha256(f.read_bytes()).hexdigest())
 for mod in ['foundation_foundation','runtime_runtime','ui_ui','animation_animation']:
  v=z.read('META-INF/androidx.compose.'+mod+'.version').decode().strip()
  print(mod,v)
  assert v==('1.13.1' if name=='stable' else '1.11.4')
 print(z.read('META-INF/androidx.activity_activity-compose.version'))
