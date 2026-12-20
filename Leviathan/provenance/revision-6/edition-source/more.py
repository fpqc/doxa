import pypdfium2 as pdf,re
for n,items in [('si',[(205,'contumely'),(383,'Steven'),(303,'Barnabas')]),('ox',[(55,'infinite magnitude'),(311,'contumely')])]:
 d=pdf.PdfDocument(n+'.pdf')
 for j,kw in items:
  p=d[j-1];t=p.get_textpage();v=t.get_text_range().lower();i=v.find(kw.lower())
  print(n,j,v[max(i-40,0):i+166])
  y=t.get_charbox(i)[1]
  im=p.render(scale=840/p.get_width()).to_pil()
  y=im.height-int(840*y/p.get_width());im.crop((0,y-70,840,y+196)).save('extra'+str(j)+'.jpg')

