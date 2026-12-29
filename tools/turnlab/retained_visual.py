"""Check the four slowed, scripted transitions in a successful --visual capture."""
from pathlib import Path
from PIL import Image
import sys
d=Path('build')/sys.argv[1]
blue,gold=(24,105,172),(255,188,66)
for i in range(4):
    start,end=(blue,gold) if i%2==0 else (gold,blue)
    for phase in ('mid','end'):
        image=Image.open(d/f'{phase}{i}.png').convert('RGB')
        assert image.size==(1008,2244)
        region=image.crop((0,180,1008,2064))
        colors=region.getcolors()
        print(i,phase,colors)
        if phase=='end':
            assert colors==[(1008*1884,end)]
        else:
            assert {color for n,color in colors}=={blue,gold}
            left,right=(end,start) if i==1 else (start,end)
            for y in range(0,1884,20):
                row=list(region.crop((0,y,1008,y+1)).getdata())
                split=row.index(right)
                assert split>0 and row==[left]*split+[right]*(1008-split)
