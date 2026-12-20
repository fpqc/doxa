import pypdfium2 as pdf,json,re,sys
from PIL import Image,ImageDraw
d=pdf.PdfDocument("../../revision-6/edition-source/si.pdf");p=json.load(open('evidence.json'))
ids=sys.argv[1:] or [i for i,x in p.items() if len(x[4].split())>=6]
items=[]
for i in ids:
 n,score,pos,size=p[i][7]
 page=d[n-1];t=page.get_textpage()
 st=t.get_text_range(0,t.count_chars())
 a=[j for j,c in enumerate(st.lower()) if re.match('[a-z0-9]',c)]
 y=[t.get_charbox(j)[1] for j in a[pos:pos+size] if j<t.count_chars()]
 if not y:continue
 w,h=page.get_size();s=740/w
 im=page.render(scale=s,crop=(0,max(0,min(y)-65),0,max(0,h-max(y)-80))).to_pil()
 draw=ImageDraw.Draw(im);draw.text((1,2),i,fill='red')
 items.append(im)
 t.close();page.close()
for i in range(0,len(items),15):
 z=items[i:i+15];out=Image.new('RGB',(740,sum(x.height for x in z)+5*len(z)),'white');y=0
 for x in z:out.paste(x,(0,y));y+=x.height+5
 out.save('big'+str(i//15)+'.jpg')




