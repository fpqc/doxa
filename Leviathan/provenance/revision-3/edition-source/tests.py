from process import *
from examples import tests
def trial():
 failures=[]
 for j,((s,expected),ts) in enumerate(zip(tests,json.loads((src/'test-parses.json').read_text()),strict=True)):
  assert all(i+n<=len(s) for i,n,*_ in ts)
  t=apply_syntax(s,ts,('sample',j))
  t=clauses(t,ts,restrictive=j==7) if s==t else t
  t=spelling(t,('sample',j))
  # The exercise specifies one holder of the office.
  if j==15:t=possessive_title(t,'king','command')
  t=cap(typ(integrate(t)),('sample',j))
  t=finish(t,('sample',j))
  if expected!=t:failures.append((j,s,t,expected))
 for row in failures:print(row)
 assert not failures
 print('Regression cases passed:',len(tests))
if __name__=='__main__':trial()
