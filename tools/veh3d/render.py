# Builds simple 3D vehicles in code and renders each one, lit and shaded, at 48 headings into a picture sheet for the app.
import numpy as np, math, sys
from PIL import Image, ImageFilter
WHITE=(0.95,0.95,0.94); GLASS=(0.09,0.13,0.19); TIRE=(0.07,0.07,0.08); HUB=(0.55,0.57,0.6); DECK=(0.2,0.22,0.25); DARK=(0.11,0.12,0.13); LAMP=(1.0,0.93,0.7); RED=(0.8,0.1,0.08); SKI=(0.16,0.17,0.19); SEAT=(0.05,0.05,0.06); METAL=(0.42,0.44,0.47); JACKET=(0.14,0.15,0.17)
T='tint'   # parts that take the rider's colour
class Mesh:
    def __init__(s): s.tris=[]; s.cols=[]; s.tint=[]
    def add(s, tris, col):
        tris=np.asarray(tris,float); c=tris.reshape(-1,3).mean(0)
        for t in tris:
            n=np.cross(t[1]-t[0],t[2]-t[0])
            if np.dot(n, t.mean(0)-c)<0: t=t[[0,2,1]]
            s.tris.append(t); s.cols.append((1,1,1) if col==T else col); s.tint.append(col==T)
    def merge(s, o, dx=0, dy=0, dz=0, k=1.0):
        for t,c,f in zip(o.tris,o.cols,o.tint): s.tris.append(t*k+np.array([dx,dy,dz])); s.cols.append(c); s.tint.append(f)
    def hull(s, pts8, col):           # 8 corners: bottom 4 then top 4, same order round
        p=np.asarray(pts8,float); q=[(0,1,2,3),(4,5,6,7),(0,1,5,4),(1,2,6,5),(2,3,7,6),(3,0,4,7)]
        s.add([[p[a],p[b],p[c]] for a,b,c,d in q]+[[p[a],p[c],p[d]] for a,b,c,d in q], col)
    def box(s, x0,x1,y0,y1,z0,z1,col): s.hull([(x0,y0,z0),(x1,y0,z0),(x1,y1,z0),(x0,y1,z0),(x0,y0,z1),(x1,y0,z1),(x1,y1,z1),(x0,y1,z1)],col)
    def prof(s, pts, w, col):         # side outline (x, z[, half-width]) pulled across the vehicle; convex outlines only
        P=[(p[0],p[1],p[2] if len(p)>2 else w) for p in pts]; n=len(P); tr=[]
        L=[np.array((x,hw,z)) for x,z,hw in P]; R=[np.array((x,-hw,z)) for x,z,hw in P]
        for i in range(1,n-1): tr+= [[L[0],L[i],L[i+1]],[R[0],R[i],R[i+1]]]
        for i in range(n): j=(i+1)%n; tr+=[[L[i],L[j],R[j]],[L[i],R[j],R[i]]]
        s.add(tr,col)
    def wheel(s, x,y,z,r,w,col=TIRE,n=14):
        for rr,ww,cc in ((r,w,col),(r*0.52,w+0.03,HUB)):
            a=[2*math.pi*i/n for i in range(n)]; A=[np.array((x+rr*math.cos(t),y-ww/2,z+rr*math.sin(t))) for t in a]; B=[p+np.array((0,ww,0)) for p in A]; tr=[]
            for i in range(n):
                j=(i+1)%n; tr+=[[A[i],A[j],B[j]],[A[i],B[j],B[i]]]
                if 0<i<n-1: tr+=[[A[0],A[i],A[i+1]],[B[0],B[i],B[i+1]]]
            s.add(tr,cc)
    def ball(s, x,y,z,r,col,n=10,m=7):
        V=[[np.array((x+r*math.sin(math.pi*j/m)*math.cos(2*math.pi*i/n), y+r*math.sin(math.pi*j/m)*math.sin(2*math.pi*i/n), z+r*math.cos(math.pi*j/m))) for i in range(n)] for j in range(m+1)]; tr=[]
        for j in range(m):
            for i in range(n): k=(i+1)%n; tr+=[[V[j][i],V[j+1][i],V[j+1][k]],[V[j][i],V[j+1][k],V[j][k]]]
        s.add([t for t in tr if np.linalg.norm(np.cross(t[1]-t[0],t[2]-t[0]))>1e-9],col)
    def beam(s, a, b, th, col):
        a=np.array(a,float); b=np.array(b,float); d=b-a; d/=np.linalg.norm(d); u=np.cross(d,(0,0,1));
        if np.linalg.norm(u)<1e-6: u=np.array((0,1,0.0))
        u/=np.linalg.norm(u); v=np.cross(d,u); h=th/2
        s.hull([a-u*h-v*h,a+u*h-v*h,a+u*h+v*h,a-u*h+v*h,b-u*h-v*h,b+u*h-v*h,b+u*h+v*h,b-u*h+v*h],col)

def sled(rider=False):
    m=Mesh()
    m.box(-1.75,0.15,-0.2,0.2,0.05,0.34,DARK)                         # track
    m.box(-1.7,0.2,-0.22,0.22,0.34,0.5,METAL)                         # tunnel
    m.prof([(-1.15,0.5),(0.25,0.5),(0.25,0.86),(-0.25,0.8),(-1.15,0.62)],0.15,SEAT)   # seat
    m.prof([(0.15,0.28,0.36),(1.42,0.3,0.14),(1.48,0.48,0.12),(1.0,0.78,0.3),(0.45,1.02,0.3),(0.2,0.95,0.33)],0.3,T)   # hood and side panels
    m.prof([(0.5,1.0),(0.86,0.84),(0.62,1.2)],0.2,GLASS)               # windshield
    m.box(1.4,1.5,-0.1,0.1,0.42,0.52,LAMP)
    m.beam((0.36,-0.4,1.14),(0.36,0.4,1.14),0.06,SEAT); m.beam((0.42,0,0.9),(0.36,0,1.14),0.07,METAL)
    for sy in (-1,1):
        y=sy*0.5; m.box(0.55,1.72,y-0.07,y+0.07,0.0,0.06,SKI); m.hull([(1.72,y-0.07,0.0),(1.95,y-0.06,0.2),(1.95,y+0.06,0.2),(1.72,y+0.07,0.0),(1.72,y-0.07,0.06),(1.93,y-0.06,0.26),(1.93,y+0.06,0.26),(1.72,y+0.07,0.06)],SKI)
        m.beam((1.1,y,0.06),(1.0,sy*0.26,0.5),0.07,METAL); m.beam((1.1,y,0.1),(0.75,sy*0.24,0.36),0.05,METAL)
    m.box(-1.86,-1.7,-0.26,0.26,0.4,0.46,METAL)                       # rear bumper
    if rider:
        m.prof([(-0.5,0.82),(0.0,0.82),(0.22,1.5),(-0.2,1.56)],0.2,JACKET); m.ball(0.1,0,1.72,0.19,WHITE)
        for sy in (-1,1): m.beam((0.05,sy*0.22,1.42),(0.36,sy*0.36,1.14),0.1,JACKET); m.beam((-0.2,sy*0.2,0.85),(0.3,sy*0.33,0.45),0.13,JACKET)
    return m

def truckbase(m, body, L=3.15, bed=True, suv=False):
    W=1.01
    m.prof([(-L,0.5),(L-0.12,0.5),(L,0.62),(L,1.02),(L-0.1,1.2,W-0.04),(1.25,1.3),(-L,1.3)],W,body)          # body up to the beltline, hood included
    cab0,cab1=( -2.9,1.2) if suv else (-0.7,1.2)
    m.prof([(cab1,1.3),(cab1-0.62,1.98),(cab0+0.12,1.98),(cab0,1.3)],W-0.1,GLASS)                              # glass
    m.prof([(cab1-0.6,1.98),(cab1-0.7,2.05),(cab0+0.2,2.05),(cab0+0.1,1.98)],W-0.08,body)                      # roof
    for x in ((cab1-0.66,cab1-0.56),(cab0+0.1,cab0+0.2)) + (((cab0+cab1)/2-0.55,(cab0+cab1)/2-0.45),):         # pillars
        m.box(x[0],x[1],-(W-0.07),W-0.07,1.3,1.99,body)
    m.box(L-0.02,L+0.06,-0.78,0.78,0.66,1.08,DARK); m.box(L,L+0.16,-W,W,0.42,0.62,METAL)                       # grille, front bumper
    for sy in (-1,1):
        m.box(L-0.03,L+0.05,sy*0.98-0.2*(sy>0)-0.0,sy*0.98+0.2*(sy<0),0.82,1.06,LAMP) if False else m.box(L-0.03,L+0.05,min(sy*0.8,sy*0.99),max(sy*0.8,sy*0.99),0.84,1.06,LAMP)
        m.box(-L-0.04,-L+0.02,min(sy*0.82,sy*0.99),max(sy*0.82,sy*0.99),0.9,1.25,RED)
        m.box(0.95,1.12,min(sy*W,sy*(W+0.24)),max(sy*W,sy*(W+0.24)),1.28,1.5,body)                             # mirrors
        for wx in (L-1.15,-L+1.2): m.wheel(wx,sy*(W-0.12),0.44,0.44,0.34)
    m.box(-L-0.14,-L,-W,W,0.42,0.6,METAL)
    if bed and not suv:
        m.box(-L+0.08,-0.82,-(W-0.1),W-0.1,1.02,1.31,DARK)                                                     # open bed, dark inside
    return m
def truckdeck():
    m=truckbase(Mesh(),WHITE,bed=False)
    m.box(-3.55,-0.72,-1.24,1.24,1.36,1.5,DECK)                                                                # the deck: wider than the truck, out past the tailgate
    for sy in (-1,1): m.box(-3.55,-0.72,min(sy*1.2,sy*1.26),max(sy*1.2,sy*1.26),1.5,1.58,METAL)
    m.box(-0.78,-0.7,-1.24,1.24,1.5,1.95,METAL)                                                                # headache rack
    s=sled()
    for sy in (-1,1): m.merge(s,dx=-1.95,dy=sy*0.62,dz=1.5,k=0.86)
    return m
def pickup(): return truckbase(Mesh(),T)
def suv(): return truckbase(Mesh(),T,L=2.5,suv=True)
def sxs():
    m=Mesh(); W=0.78
    for sy in (-1,1):
        for wx in (1.05,-1.05): m.wheel(wx,sy*0.72,0.38,0.38,0.3)
        m.beam((0.45,sy*0.66,0.95),(0.2,sy*0.66,1.82),0.08,DARK); m.beam((0.2,sy*0.66,1.82),(-0.75,sy*0.66,1.82),0.08,DARK); m.beam((-0.75,sy*0.66,1.82),(-0.95,sy*0.66,0.95),0.08,DARK)
        m.box(-0.55,-0.1,min(sy*0.1,sy*0.56),max(sy*0.1,sy*0.56),0.6,1.25,SEAT)
    m.beam((0.2,-0.66,1.82),(0.2,0.66,1.82),0.08,DARK); m.beam((-0.75,-0.66,1.82),(-0.75,0.66,1.82),0.08,DARK)
    m.prof([(-1.5,0.4),(1.5,0.4),(1.55,0.62),(1.5,0.8,0.5),(0.5,1.0),(-1.5,0.95)],0.68,T)
    m.box(-0.62,0.42,-0.6,0.6,0.5,0.99,DARK); m.box(-1.48,-0.98,-0.6,0.6,0.96,1.1,DARK)
    m.box(1.5,1.58,-0.5,-0.2,0.62,0.76,LAMP); m.box(1.5,1.58,0.2,0.5,0.62,0.76,LAMP)
    return m
def atv():
    m=Mesh()
    for sy in (-1,1):
        for wx in (0.62,-0.62): m.wheel(wx,sy*0.5,0.3,0.3,0.26)
        m.box(0.3,0.98,min(sy*0.22,sy*0.62),max(sy*0.22,sy*0.62),0.6,0.7,T); m.box(-0.98,-0.3,min(sy*0.22,sy*0.62),max(sy*0.22,sy*0.62),0.6,0.7,T)
        m.beam((-0.15,sy*0.16,1.2),(0.28,sy*0.34,0.98),0.09,JACKET); m.beam((-0.35,sy*0.2,0.85),(0.0,sy*0.36,0.45),0.12,JACKET)
    m.prof([(-0.95,0.35),(1.0,0.35),(1.05,0.6),(0.5,0.9),(-0.9,0.7)],0.24,T)
    m.prof([(-0.85,0.7),(0.1,0.7),(0.1,0.92),(-0.8,0.86)],0.17,SEAT)
    m.beam((0.28,-0.38,1.0),(0.28,0.38,1.0),0.05,SEAT); m.box(1.0,1.08,-0.14,0.14,0.5,0.64,LAMP)
    m.prof([(-0.45,0.86),(-0.05,0.86),(0.12,1.42),(-0.25,1.46)],0.19,JACKET); m.ball(0.02,0,1.62,0.18,WHITE)
    return m
VEH={1:('sled',lambda: sled(True),4.6),2:('truckdeck',truckdeck,7.9),3:('pickup',pickup,7.4),4:('suv',suv,6.3),5:('sxs',sxs,4.4),6:('atv',atv,3.3)}   # name, builder, metres the frame spans
import os
FRAMES=48; FR=160; SS=3; TILT=math.radians(float(os.environ.get('BFT','32'))); SUF=os.environ.get('BFS','')      # BFT: camera angle from straight down; BFS: added to the file name
LIGHT=np.array((-0.5,-0.42,0.76)); LIGHT/=np.linalg.norm(LIGHT)
def render(mesh, span, hdg):
    N=FR*SS; tris=np.array(mesh.tris); cols=np.array(mesh.cols); tint=np.array(mesh.tint)
    th=math.radians(hdg); f=np.array((math.sin(th),math.cos(th),0)); l=np.array((-math.cos(th),math.sin(th),0)); up=np.array((0,0,1.0))
    Wd=tris[...,0:1]*f+tris[...,1:2]*l+tris[...,2:3]*up                   # model -> world (x east, y north, z up)
    k=N/span; sx=N/2+Wd[...,0]*k; sy=N/2-(Wd[...,1]*math.cos(TILT)+Wd[...,2]*math.sin(TILT))*k+0.5*math.sin(TILT)*k; dep=-Wd[...,1]*math.sin(TILT)+Wd[...,2]*math.cos(TILT)
    nrm=np.cross(Wd[:,1]-Wd[:,0],Wd[:,2]-Wd[:,0]); nrm/=np.maximum(np.linalg.norm(nrm,axis=1,keepdims=True),1e-12)
    shade=0.4+0.62*np.clip(nrm@LIGHT,0,1)+0.06*np.clip(nrm[:,2],0,1)
    zb=np.full((N,N),-1e9); rgb=np.zeros((N,N,3)); kind=np.zeros((N,N),np.uint8)       # 0 empty, 1 fixed colour, 2 rider colour
    shx=N/2+(Wd[...,0]-Wd[...,2]*LIGHT[0]/LIGHT[2])*k; shy=N/2-((Wd[...,1]-Wd[...,2]*LIGHT[1]/LIGHT[2])*math.cos(TILT))*k+0.5*math.sin(TILT)*k; sh=np.zeros((N,N),bool)
    def fill(X,Y,cb):
        x0=max(int(math.floor(X.min())),0); x1=min(int(math.ceil(X.max()))+1,N); y0=max(int(math.floor(Y.min())),0); y1=min(int(math.ceil(Y.max()))+1,N)
        if x0>=x1 or y0>=y1: return
        px,py=np.meshgrid(np.arange(x0,x1)+0.5,np.arange(y0,y1)+0.5); d=(Y[1]-Y[2])*(X[0]-X[2])+(X[2]-X[1])*(Y[0]-Y[2])
        if abs(d)<1e-9: return
        a=((Y[1]-Y[2])*(px-X[2])+(X[2]-X[1])*(py-Y[2]))/d; b=((Y[2]-Y[0])*(px-X[2])+(X[0]-X[2])*(py-Y[2]))/d; c=1-a-b
        cb(slice(y0,y1),slice(x0,x1),(a>=0)&(b>=0)&(c>=0),a,b,c)
    for i in range(len(tris)):
        def cb(ys,xs,inside,a,b,c,i=i):
            z=a*dep[i,0]+b*dep[i,1]+c*dep[i,2]; win=inside&(z>zb[ys,xs])
            zb[ys,xs][win]=z[win]; rgb[ys,xs][win]=np.clip(cols[i]*shade[i],0,1); kind[ys,xs][win]=2 if tint[i] else 1
        fill(sx[i],sy[i],cb)
        def cs(ys,xs,inside,a,b,c): sh[ys,xs]|=inside
        fill(shx[i],shy[i],cs)
    body=(kind>0)
    edge=np.array(Image.fromarray((body*255).astype(np.uint8)).filter(ImageFilter.MaxFilter(2*SS+1)))/255.0          # dark rim so it reads on any map
    shadow=np.array(Image.fromarray((sh*255).astype(np.uint8)).filter(ImageFilter.GaussianBlur(SS*2.2)))/255.0*0.42
    under_a=np.maximum(edge*0.9,shadow); base=np.zeros((N,N,4)); fixed=(kind==1)
    base[...,3]=np.where(fixed,1.0,np.where(kind==2,0.0,under_a)); base[...,:3]=np.where(fixed[...,None],rgb,0.03)
    base[kind==2,3]=1.0; base[kind==2,:3]=0.03                               # dark under the rider-colour parts, so their soft edges never show the map through
    mask=np.zeros((N,N,4)); mask[...,:3]=rgb; mask[...,3]=(kind==2)
    def down(im):
        pm=im.copy(); pm[...,:3]*=pm[...,3:4]; pm=pm.reshape(FR,SS,FR,SS,4).mean((1,3)); a=np.maximum(pm[...,3:4],1e-6); pm[...,:3]/=a; return (np.clip(pm,0,1)*255+0.5).astype(np.uint8)
    return down(base),down(mask)
def sheet(vid):
    name,build,span=VEH[vid]; mesh=build(); cols=8; rows=FRAMES//cols
    out=np.zeros((rows*2*FR,cols*FR,4),np.uint8)
    for i in range(FRAMES):
        b,m=render(mesh,span,i*360/FRAMES); r,c=divmod(i,cols)
        out[r*FR:(r+1)*FR,c*FR:(c+1)*FR]=b; out[(rows+r)*FR:(rows+r+1)*FR,c*FR:(c+1)*FR]=m
    Image.fromarray(out,'RGBA').save(f'/home/claude/veh3d/out/v{vid}{SUF}.webp',quality=86,method=6,alpha_quality=92)
    Image.fromarray(out,'RGBA').save(f'/home/claude/veh3d/out/v{vid}{SUF}.png')
    return len(mesh.tris)
if __name__=='__main__':
    for v in (sys.argv[1:] or VEH): print(v, VEH[int(v)][0], sheet(int(v)), 'triangles')
