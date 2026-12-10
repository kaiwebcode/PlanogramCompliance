"""Regression checks, including pixel modifications that must change verdicts."""
import json, tempfile
from pathlib import Path
import cv2
import numpy as np
from analyze import analyze, ROOT, load
cfg=json.loads((ROOT/'geometry.json').read_text()); w,h=cfg['canvas']
E=cv2.resize(load(ROOT/'expected_planogram.jpeg'),(w,h),interpolation=cv2.INTER_AREA)
A=cv2.resize(load(ROOT/'actual_display.jpeg'),(w,h),interpolation=cv2.INTER_AREA)
checks=[]
def check(name,r,want=None,status='ANALYZED'):
    assert r['status']==status,(name,r)
    counts=[r.get(k) for k in ('matches','mismatches','uncertain','missing')]
    if want is not None: assert counts==want,(name,counts,want)
    checks.append({'test':name,'status':status,'counts_match_mismatch_uncertain_missing':counts,'passed':True})
    return r
with tempfile.TemporaryDirectory() as d:
    def run(im,name):
        p=Path(d)/(name+'.png');cv2.imwrite(str(p),im);return analyze(p)
    check('Provided actual photograph',analyze(ROOT/'actual_display.jpeg'),[11,3,0,3])
    check('Approved image as actual',analyze(ROOT/'expected_planogram.jpeg'),[14,0,0,0])
    # Replace pixels in empty position with a different known SKU; do not modify metadata.
    B=A.copy(); x,y,x2,y2=cfg['slots'][3]['box']; t=load(ROOT/'templates/SKU103.png'); B[y:y2,x:x2]=cv2.resize(t,(x2-x,y2-y))
    r=check('Wrong SKU inserted into missing position',run(B,'wrong'),[11,3,0,2]);assert r['findings'][3]['observed_sku']=='SKU103'
    # Restore correct product in same position.
    B=A.copy();B[y:y2,x:x2]=E[y:y2,x:x2];check('Correct SKU restored',run(B,'restore'),[12,2,0,2])
    # Unknown occupied patch must not be called missing or assigned a SKU.
    B=E.copy();B[y:y2,x:x2]=(180,180,180); check('Unrecognizable occupied slot',run(B,'unknown'),[13,0,1,0])
    check('Unrelated blank image',run(np.full_like(E,128),'unrelated'),status='INSUFFICIENT_EVIDENCE')
    # An alternate input size with the same complete framing is supported.
    check('Rescaled sample',run(cv2.resize(A,(1152,720)),'resized'),[11,3,0,3])
    # Same background with one obscured product.
    B=E.copy();B[y:y2,x:x2]=cv2.GaussianBlur(B[y:y2,x:x2],(99,99),0);check('Blurred product',run(B,'blur'),[13,0,1,0])
Path(__file__).with_name('verification_results.json').write_text(json.dumps(checks,indent=2)+'\n')
print(f'{len(checks)}/{len(checks)} checks passed')
