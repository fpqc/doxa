from source import *
names=set("""cadmus christians tarquin agag diotrephes academus reubenites urim thummin achor capitol eumenides furies mercury gauls pan charon muses cupid priapus nostradamus saturn amazons aristides indies solon septuagint addo psalter canticles habakkuk clement pentecost python micah hebraisms apocalypse hades tophet levite decalogue levitical simeon silvester dives neptune laban shrove tuesdays rogation archipelago academia stoa academics peripatetics aristotelity saviour bibles godhead""".split())
spell=dict(zip("fiftly sixtly eightly herealt oftner reflexion restauration phantastical afrique mixt possest exprest profest dipt threatning weakning ministery darkned strengthned sweetned hearkning entended nerest seisure".split(),"fifthly sixthly eighthly herald oftener reflection restoration fantastical Africa mixed possessed expressed professed dipped threatening weakening ministry darkened strengthened sweetened hearkening intended nearest seizure".split(),strict=True))
holds={'romants':'historical noun','unsufficient':'historical prefix','uncapable':'historical prefix','substract':'audible s in the older stem','scutchions':'historical short form, no added syllable','middest':'preserve syllable','throughly':'preserve historical pronunciation','slipt':'quoted psalm','an universal':'article','an hospital':'article','an head':'article','an university':'article'}
new=data.copy()
reasons={}
def edit(k,s):
 def sub(m):
  w=m[0];u=w.lower();i=m.start()
  if u in spell:
   v=spell[u];v=v[0].upper()+v[1:] if w[0].isupper() else v
   if v!=w:reasons[w,v]='orthography'
   return v
  if not w.islower():return w
  pre=s[:i];post=s[m.end():]
  if w in names or (w=='apocrypha' and 'called apocrypha' not in s and not pre.endswith('for ')) or (w=='tabernacles' and re.search('feast of (the )?$',pre)) or (w=='libertines' and k=='ch46') or (k=='ch33' and ((w=='kings' and pre.endswith('books of the ')) or (w=='chronicles' and pre.endswith(('books of the ','kings, and the '))) or w in ['proverbs','psalms'] or (w=='judges' and pre.endswith('Joshua, ')) or (w=='son' and pre.endswith('Father, ')) or w=='song' and post.startswith(' of songs') or w=='songs' and pre.endswith('song of '))) or (w=='son' and post.startswith(' our blessed')) or (w=='more' and post.startswith('-fields')) or (w=='exchange' and pre.endswith('Paul’s church, and from the ')):
   reasons[w,w.capitalize()]='proper name or title';return w.capitalize()
  return w
 return re.sub(r'\b[A-Za-z]+\b',sub,s)
for k in et:
 if k in ['notes','contents']:continue
 f=k+'.xhtml'
 new[f]=re.sub(r'(?<=>)[^<>]+(?=<)',lambda m:edit(k,m[0]),data[f])
# mirror the edited headings exactly in the navigation
for k in et:
 if k in ['notes','contents']:continue
 for old,h in zip(et[k].iter(),ET.fromstring(new[k+'.xhtml']).iter(),strict=True):
  if tag(h) in ['h1','h2'] and spoken(old)!=spoken(h):
   a,b=spoken(old),spoken(h)
   print('heading',a,'->',b)
   new['contents.xhtml']=new['contents.xhtml'].replace('>'+a+'<','>'+b+'<')
assert new['ch38.xhtml'].count('chap. 65:20, 21.')==1
new['ch38.xhtml']=new['ch38.xhtml'].replace('chap. 65:20, 21.', 'chap. 65:20, 21. <a href="#isaiah" id="isaiah-ref" epub:type="noteref" role="doc-noteref" class="noteref" aria-label="Editorial note on Isaiah">[Ed.]</a>').replace('</body>', '<aside id="isaiah" epub:type="footnote" role="doc-footnote" class="editorial"><p><a href="#isaiah-ref" role="doc-backlink" aria-label="Return to Isaiah citation">[Ed.]</a> Isaiah 66:20–21. The 1651 printing gives chapter 65. Molesworth prints 66 (vol. III, p. 454).</p></aside></body>')
disclosure='The editors compared Gutenberg 3207 with the Smithsonian 1651 Head, the Oxford 1909 textual tradition and Molesworth (1839). Independent reviewers consulted the University of Adelaide edition. The editors received their recommendations and did not consult the Adelaide text or use it as a textual witness.'
new['notes.xhtml']=data['notes.xhtml'].replace('This sixth reading edition begins','This Doxa reading edition restores the text from historical sources and modernises spelling. It begins').replace('though the passage appears to belong to Isaiah 66','with a linked correction to Isaiah 66:20–21').replace('<h2>From the Gutenberg transcription', '''<h2>Names and forms</h2><p>Chapter XLII retains Ursicinus at both mentions of Damasus, following the 1651 printing (pp. 291 and 293). Ammianus Marcellinus, <cite>Res Gestae</cite> XXVII.3.12, has Ursinus in the Latin Library text consulted for this name alone. The articles in “an universal”, “an hospital”, “an head” and “an university” preserve Hobbes’s grammar.</p><h2>Sources and review</h2><p>'''+disclosure+'''</p><p>The historical comparisons use the Smithsonian Libraries scan and the Oxford and Molesworth texts distributed by the Online Library of Liberty. The Oxford copy is a later reprint. The Gutenberg transcribers describe their own earlier sources below.</p><h2>Illustrations and type</h2><p>The frontispiece reproduces the British Museum’s 1651 impression, 1858,0417.283, via Wikimedia Commons, cropped and straightened. The cover is a modern AI-generated painting after the engraving in the Smithsonian copy. Headings use Cormorant SC. See the <a href="licence.xhtml">font licence</a>.</p><h2>From the Gutenberg transcription''')
if __name__=='__main__':
 print(reasons)
 print([(k,m[0]) for k,s in B.items() for m in re.finditer(r'\b\w+\b',s) if m[0].lower() in spell and s[:m.start()].count('“')>s[:m.start()].count('”')])


