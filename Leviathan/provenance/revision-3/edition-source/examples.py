from corpus import *
tests=[]
spec=(src/'specification.md').read_text('utf8')
for section in ['20.2','20.3','20.4']:
 for line in spec.split('### '+section)[1].split('###')[0].splitlines():
  if line.startswith('| ') and 'Input' not in line:
   a,b=map(str.strip,line.strip('|').split('|'))
   if section=='20.3':b=a
   if section=='20.4':
    b=a.replace('wiser then his','wiser than his').replace('kings command','king’s command')
   tests.append((a,b))
tests.extend([('The arts, which men exercise for their maintenance, are many.','The arts, which men exercise for their maintenance, are many.'),('The men, who had all consented, departed.','The men, who had all consented, departed.'),('The Prince hath Honour, and Virtue.','The prince hath honour and virtue.'),('A god was named.','A god was named.'),('He heareth and doeth.','He heareth and doeth.'),('The gods departed.','The gods departed.'),('He was wiser then.','He was wiser then.'),('He had more then his friend.','He had more than his friend.'),('The king ruled then and afterwards.','The king ruled then and afterwards.'),('The prisoner (unless the law forbids it) may depart.','The prisoner (unless the law forbids it) may depart.')])
if __name__=='__main__':
 from parse import parse
 samples=[a[0]+a[1:].lower().replace(' i ',' I ') for a,b in tests]
 (src/'test-parses.json').write_text(json.dumps([[[i,len(w),*other] for i,w,*other in t] for t in parse(samples)]),encoding='utf8')
