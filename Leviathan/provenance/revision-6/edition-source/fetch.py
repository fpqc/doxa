import requests,concurrent.futures as cf,bs4,pathlib
urls=["https://library.si.edu/digital-library/book/leviathan00hobba","https://oll.libertyfund.org/titles/smith-leviathan-1909-ed","https://oll.libertyfund.org/titles/hobbes-the-english-works-vol-iii-leviathan","https://archive.org/metadata/leviathan00hobba"]
def fetch(item):
 name,url=item
 try:
  r=requests.get(url,timeout=65);print(name,r.status_code,len(r.content),flush=True);r.raise_for_status();pathlib.Path(name).write_bytes(r.content)
  if name.endswith('html'):print([a.get('href') for a in bs4.BeautifulSoup(r.content,'html.parser').select('a[href]') if any(x in a['href'] for x in ['.pdf','.epub','archive.org'])])
 except Exception as e:print(str(e)[:200])
def run(items):
 with cf.ThreadPoolExecutor(6) as t:list(t.map(fetch,items))
if __name__=='__main__':run([(str(i)+'.html',u) for i,u in enumerate(urls)])
