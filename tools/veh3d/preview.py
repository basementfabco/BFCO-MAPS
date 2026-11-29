import sys, numpy as np
from PIL import Image
FR=160
def frames(vid, col, idx, zoom=2):
    im=np.array(Image.open(f'out/v{vid}.webp').convert('RGBA')).astype(float)/255; rows=im.shape[0]//FR//2; out=[]
    for i in idx:
        r,c=divmod(i,8); b=im[r*FR:(r+1)*FR,c*FR:(c+1)*FR]; m=im[(rows+r)*FR:(rows+r+1)*FR,c*FR:(c+1)*FR]
        bg=np.zeros((FR,FR,3)); bg[:]=(0.78,0.8,0.74) if (len(out)%2==0) else (0.16,0.2,0.17)
        o=bg*(1-b[...,3:4])+b[...,:3]*b[...,3:4]; t=m[...,:3]*np.array(col); o=o*(1-m[...,3:4])+t*m[...,3:4]
        out.append(Image.fromarray((o*255).astype(np.uint8)).resize((FR*zoom,FR*zoom),Image.LANCZOS))
    return out
if __name__=='__main__':
    vids=[int(v) for v in sys.argv[1].split(',')]; idx=[0,5,12,19,26,33,42]
    sheet=Image.new('RGB',(len(idx)*322,len(vids)*322),'#333')
    for j,v in enumerate(vids):
        for i,f in enumerate(frames(v,(1.0,0.42,0.07),idx)): sheet.paste(f,(i*322,j*322))
    sheet.save('preview.png')
