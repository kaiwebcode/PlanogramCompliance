"""PG001 camera slot matching experiment; requires a geometrically aligned canvas."""
import cv2 as cv
import numpy as np

def camera_scores(im,box,templates):
    x,y,x2,y2=box; w=x2-x;h=y2-y
    dx=round(w*.14);dy=round(h*.12)
    l=max(0,x-dx);t=max(0,y-dy);r=min(im.shape[1],x2+dx);b=min(im.shape[0],y2+dy)
    reg=im[t:b,l:r]; reg=cv.resize(reg,(round(reg.shape[1]*96/w),round(reg.shape[0]*160/h)))
    g=cv.cvtColor(reg,cv.COLOR_BGR2GRAY); scores=[]
    for sku,template in templates.items():
        best=-1.; best_rect=None
        for scale in (.90,.95,1.,1.05,1.1):
            tt=cv.resize(template,(round(96*scale),round(160*scale)))
            tt=cv.GaussianBlur(tt,(5,5),0)
            if tt.shape[0]>reg.shape[0] or tt.shape[1]>reg.shape[1]: continue
            a=cv.matchTemplate(reg,tt,cv.TM_CCOEFF_NORMED)
            b=cv.matchTemplate(g,cv.cvtColor(tt,cv.COLOR_BGR2GRAY),cv.TM_CCOEFF_NORMED)
            _,v,_,(xx,yy)=cv.minMaxLoc(.65*a+.35*b)
            if np.isfinite(v) and v>best: best=v;best_rect=(xx,yy,tt.shape[1],tt.shape[0])
        scores.append((best,sku,best_rect))
    scores.sort(reverse=True)
    best,sku,rect=scores[0];margin=best-scores[1][0]
    if rect is None:return None,best,margin,0,0
    xx,yy,ww,hh=rect; p=g[yy:yy+hh,xx:xx+ww];edges=float(np.mean(cv.Canny(p,45,100)>0));detail=float(np.mean(cv.absdiff(p,cv.GaussianBlur(p,(9,9),0))))
    return (sku if best>=.88 and margin>=.055 and edges>=.025 and detail>=2 else None),best,margin,edges,detail
