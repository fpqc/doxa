from source import *
import shutil
disclosure='Independent reviewers consulted Adelaide. The implementing editor did not consult its text. R7 used their recommendations, the earlier project records and the historical witnesses described in README.md.'
(out/'SOURCES.txt').write_text(disclosure+'\n\n'+(prev.parent.parent/'revision-6/provenance.md').read_text('utf8')+'\n\nR7 additionally checked Ammianus for identification only, and used the British Museum impression for illustration only. See README.md. The statement above about no consultation in the earlier R6 record concerns implementation.\n','utf8')
for name in ['provenance','judgement','R5-R6-index']:
 f=out/(name+'.tsv')
 with f.open(encoding='utf8',newline='') as h:r=list(csv.reader(h,delimiter='\t'))
 if r[0][-1]!='review_disclosure':write(f.name,' '.join(r[0])+' review_disclosure',[v+[disclosure if i==0 else 'See SOURCES.txt'] for i,v in enumerate(r[1:])])
files=sorted(f for f in out.iterdir() if f.is_file() and f.suffix!='.zip' and f.name!='checksums.txt')
(out/'checksums.txt').write_text(''.join(sha(f)+'  '+f.name+'\n' for f in files),'utf8')
with ZipFile(out/'R7-review.zip','w',ZIP_DEFLATED) as z:
 for f in files+[out/'checksums.txt',out.parent/'CC0-1.0.txt',src/'OFL.txt',src/'verify.log',src/'render.log',src/'epubcheck.log']:
  z.write(f,f.name)
with ZipFile(out/'R7-review.zip') as z: assert not z.testzip()

