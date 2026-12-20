from fetch import run
a='https://oll-resources.s3.us-east-2.amazonaws.com/oll3/store/titles/'
b='https://archive.org/download/leviathan00hobba/leviathan00hobba'
run([('ox.epub',a+'869/hobbes-leviathan-1909-ed.epub'),('mo.epub',a+'585/hobbes-the-english-works-vol-iii-leviathan.epub'),('ox.pdf',a+'869/0161_Bk.pdf'),('mo.pdf',a+'585/0051-03_Bk.pdf'),('si.pdf',b+'.pdf'),('si.txt',b+'_djvu.txt')])
