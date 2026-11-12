#!/usr/bin/env python3
"""Rasterize exported production geometry with depth testing, without starting the game."""
from pathlib import Path
import argparse,json,struct
import numpy as np
from PIL import Image,ImageDraw

parser=argparse.ArgumentParser();parser.add_argument('directory',type=Path);args=parser.parse_args()
W,H=1100,850

def box(low,high):
    x,y,z=low;X,Y,Z=high
    p=np.array([[x,y,z],[X,y,z],[X,Y,z],[x,Y,z],[x,y,Z],[X,y,Z],[X,Y,Z],[x,Y,Z]],float)
    faces=[[0,1,2,3],[5,4,7,6],[4,0,3,7],[1,5,6,2],[3,2,6,7],[4,5,1,0]]
    return [(p[f][[0,1,2]],p[f][[0,2,3]]) for f in faces]

def render(path):
    meta=json.loads(path.with_suffix('.json').read_text());data=path.read_bytes();n,m=struct.unpack('>ii',data[:8])
    v=np.frombuffer(data,dtype='>f4',count=n*6,offset=8).astype(float).reshape(-1,6)
    idx=np.frombuffer(data,dtype='>i4',count=m,offset=8+n*24).reshape(-1,3)
    vertices=v[:,:3];triangles=[(vertices[t],(20,8,32)) for t in idx]
    width=meta['width'];height=meta['height'];bottom=meta['bottom']
    occupied=meta.get('boxes',[[a-width*.5,bottom+y,b-width*.5,a-width*.5+1,bottom+y+1,b-width*.5+1]
             for a in range(width) for y in range(height) for b in range(width)])
    for bounds in occupied:
      low=np.array(bounds[:3]);high=np.array(bounds[3:]);color=(68,123,58) if meta.get('kind')=='leaves' else (139,112,69)
      for pair in box(low,high):
       for t in pair:triangles.append((t,color))
    for pair in box((-20,-.12,-20),(20,0,20)):
      for t in pair:triangles.append((t,(105,129,100)))
    target=np.array([0,bottom+height*.5+1.4,0]);eye=target+np.array([12,-4 if bottom>0 else 7,18])*(1 if width<2 else 1.3)
    forward=target-eye;forward/=np.linalg.norm(forward);right=np.cross(forward,[0,1,0]);right/=np.linalg.norm(right);up=np.cross(right,forward)
    image=np.full((H,W,3),(183,203,224),dtype=np.uint8);depth=np.full((H,W),np.inf);light=np.array([-.4,.85,.3]);light/=np.linalg.norm(light)
    f=H/(2*np.tan(np.deg2rad(43)/2))
    for triangle,color in triangles:
      rel=triangle-eye;z=rel@forward
      if np.min(z)<.05:continue
      sx=W*.5+(rel@right)/z*f;sy=H*.5-(rel@up)/z*f
      lo=np.maximum([0,0],np.floor([sx.min(),sy.min()]).astype(int));hi=np.minimum([W-1,H-1],np.ceil([sx.max(),sy.max()]).astype(int))
      if np.any(hi<lo):continue
      den=(sy[1]-sy[2])*(sx[0]-sx[2])+(sx[2]-sx[1])*(sy[0]-sy[2])
      if abs(den)<1e-8:continue
      yy,xx=np.mgrid[lo[1]:hi[1]+1,lo[0]:hi[0]+1];xx=xx+.5;yy=yy+.5
      a=((sy[1]-sy[2])*(xx-sx[2])+(sx[2]-sx[1])*(yy-sy[2]))/den
      b=((sy[2]-sy[0])*(xx-sx[2])+(sx[0]-sx[2])*(yy-sy[2]))/den;c=1-a-b
      zz=1/(a/z[0]+b/z[1]+c/z[2]);local=depth[lo[1]:hi[1]+1,lo[0]:hi[0]+1]
      mask=(a>=0)&(b>=0)&(c>=0)&(zz<local)
      normal=np.cross(triangle[1]-triangle[0],triangle[2]-triangle[0]);normal/=max(1e-12,np.linalg.norm(normal))
      shade=.6+.4*abs(normal@light);rgb=np.clip(np.array(color)*shade,0,255).astype(np.uint8)
      if color==(20,8,32):rgb=np.clip(np.array(color)+np.array([18,5,30])*(1-abs(normal@forward))**4,0,255).astype(np.uint8)
      region=image[lo[1]:hi[1]+1,lo[0]:hi[0]+1];region[mask]=rgb;local[mask]=zz[mask]
    out=Image.fromarray(image);draw=ImageDraw.Draw(out);draw.text((20,20),path.stem+' - production geometry / software depth preview',fill=(25,25,35));out.save(path.with_suffix('.png'));print(path.with_suffix('.png'),flush=True)

for path in sorted(args.directory.glob('*.mesh')):render(path)
