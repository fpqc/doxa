from edit import *
R6=B.copy();prev=base/'revision-6'
assert digest(prev/'Leviathan-r6-reviewed.epub')=='74c963d0f3c1a8efc54096d5ec923533f6ca415783613967517cf742968205c8'
def lines(f):return (src/(f+'.txt')).read_text('utf8').splitlines()
Q={int(r[0]):r for r in readrows(prev/'residual-screen.tsv')}
F={int(i):x for i,x in json.load(open(src/'fast.json')).items()}
assert len(Q)==len(F)==790 and set(Q)==set(F)
checked=set(map(int,lines('checked')[0].split()))|{i for i,x in Q.items() if x[1].startswith('Greek')}|{1085}
ops={};answers={};notes={};issues={}
def change(i,u,v,why,kind='Restore'):
 l,m,e,b,a,c,*_=F[i];l=tuple(l);s=R6[l]
 hits=[t.start() for t in re.finditer(re.escape(u),s)]
 if not hits:raise ValueError((i,u,a,b,c))
 j=min(hits,key=lambda t:abs(t-m));assert abs(j-m)<85,(i,j,m)
 ops[i]=(l,j,u,v);answers[i]=(kind,why)
for row in lines('changes'):
 i,t=row.split(' ',1);i=int(i);a,b,r=t.split('|')
 change(i,a,b,r,'Style' if i in [3667,3848,5939,7452,8324,8338,9023,9109,11141,11931] else 'Emend' if i==3104 else 'Restore')
greek={}
for row in lines('greek'):
 i,v=row.split(' ',1);i=int(i);u=F[i][3]
 u=re.sub(r'^(Greek |Greeks |original,? )','',u).split(';')[0].split(',')[0]
 change(i,u,v,'Restore Greek from the Head image with expanded ligatures and editorial accents','Greek');greek[i]=v
def addnote(i,c,n):
 k=F[i][0][0];num=1+sum(j[0]==k for j in notes.values());marker='['+str(num)+']'
 notes[i]=(k,marker,c,n)
 return marker
labels={2489:'Exod. 32:1, 2',2491:'Judges 2:11',3899:'Verse 19, etc.',3915:'Col. 3:20',3916:'Verse 22',3919:'Matt. 23:2, 3',5242:'Sir Edward Coke, upon Littleton, lib. 2, ch. 6, fol. 97b',5293:'Prov. 7:3',7248:'Deut. 13:1, 2, 3, 4, 5',7344:'2 Kings 22:8 and 23:1, 2, 3',7347:'Josh. 4:9',7348:'Josh. 5:9',7375:'2 Sam. 6:4',8106:'Acts 1:4 and Luke 24:49',8409:'Exod. 4:1, etc.',8761:'Apoc. 20:13, 14',9139:'2 Chron. 19:2',9994:'John 3:36 and 3:18',11481:'2 Pet. 3:7, 10, 12'}
refs={int(r.split(' ',1)[0]):r.split(' ',1)[1] for r in lines('notes')}
refs[3209]='Chapter XIII'
for i,c in sorted(refs.items()):
 v=labels.get(i,c).replace('Mat. ','Matt. ').replace('Joh. ','John ')
 info={3915:'The 1651 margin gives verse 20 here and verse 22 after it. Molesworth reverses the two references.',3916:'The numbering follows the order in the 1651 margin.',3899:'The errata direct the reader to verse 19 in place of the printed 10.',3209:'The 1651 margin points back to the discussion of war.',7348:'The 1651 margin places this beside the following example from Joshua.'}.get(i,'')
 marker=addnote(i,v,info)
 u=' ('+c+')';w=marker
 if i==3209:u='as hath been shown';w=u+marker
 if i==5242:u='sr. Ed, Coke makes it'+u;w='Sir Edward Coke makes it'+marker
 if i in [6935,6938]:u+='.' 
 if i==7241:u+=' of 400 prophets, of whom the k. Of Israel';w+=' Of 400 prophets, of whom the King of Israel'
 if i==7245:u=u.strip()+' the prophet';w+=' The prophet'
 if i in [7257,7263,7335,7375,8541,10358,10366]:
  a={7257:'by',7263:'that',7335:'and',7375:'again',8541:'by',10358:'so',10366:'whereby'}[i];u+=' '+a;w+=' '+a.capitalize()
 if i==9994:u=u.strip()+' nor ';w+=' Nor '
 if i==9631:u+=': “if thy brother, saith he shall';w+=': “if thy brother,” saith he, “shall'
 change(i,u,w,'Return marginal reference to a linked footnote. '+info,'Footnote')
for i,(l,j,u,v) in sorted(ops.items(),key=lambda z:z[1][1],reverse=True):
 s=B[l];assert s[j:j+len(u)]==u,(i,u,s[j:j+len(u)])
 B[l]=s[:j]+v+s[j+len(u):]
write('notes.tsv','ID section marker reference editorial_note leaf',[(i,*z,F[i][6]) for i,z in notes.items()])
print(len(ops),len(notes))


