import pypdfium2 as pdf,json
for n in ['si','ox','mo']:
 d=pdf.PdfDocument(n+'.pdf')
 print(n,len(d),flush=True)
 pages=[]
 for p in d:
  t=p.get_textpage()
  pages.append(t.get_text_bounded())
  t.close();p.close()
 print(sum(map(len,pages)),flush=True)
 json.dump(pages,open(n+'.json','w'))
