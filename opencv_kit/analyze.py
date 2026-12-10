"""Controlled PG001 template-matching baseline; no cloud or OCR. Python 3 + OpenCV + NumPy."""
import argparse, json
from pathlib import Path
import cv2
import numpy as np
ROOT=Path(__file__).parent/'assets'/'pg001'

def load(path):
    im=cv2.imread(str(path))
    if im is None: raise ValueError(f'Cannot read {path}')
    return im

def analyze(path, corners=None):
    cfg=json.loads((ROOT/'geometry.json').read_text())
    catalog={r['SKU_ID']:r for r in json.loads((ROOT/'PG001.json').read_text())}
    expected=load(ROOT/'expected_planogram.jpeg'); actual=load(path)
    w,h=cfg['canvas']; expected=cv2.resize(expected,(w,h),interpolation=cv2.INTER_AREA)
    if corners is not None:
        # Points are the four corners of the complete reference canvas, TL TR BR BL.
        src=np.asarray(corners,dtype=np.float32).reshape(4,2)
        dst=np.float32([[0,0],[w-1,0],[w-1,h-1],[0,h-1]])
        actual=cv2.warpPerspective(actual,cv2.getPerspectiveTransform(src,dst),(w,h))
    else:
        if abs(actual.shape[1]/actual.shape[0]/(w/h)-1)>0.035:
            return {'status':'INSUFFICIENT_EVIDENCE','reason':'Image aspect ratio differs. Align/crop display before analysis.','confirmed_compliance_percent':None,'findings':[]}
        actual=cv2.resize(actual,(w,h),interpolation=cv2.INTER_AREA)
    def crop(im,box):
        x,y,x2,y2=box;return im[y:y2,x:x2]
    def score(a,b):
        return float(cv2.matchTemplate(a,b,cv2.TM_CCOEFF_NORMED)[0,0])
    frame=[]
    for b in cfg['frame_anchors']:
        a,e=crop(actual,b),crop(expected,b)
        frame.append({'correlation':score(a,e),'mae':float(np.mean(cv2.absdiff(a,e)))})
    good=sum(x['correlation']>=.80 and x['mae']<=30 for x in frame)
    if good < len(frame)-1:
        return {'status':'INSUFFICIENT_EVIDENCE','reason':'Reference shelf frame not reliably aligned. Use a corresponding straight-on display or rectify it.','confirmed_compliance_percent':None,'frame_anchors_passed':good,'findings':[]}
    templates={k:load(ROOT/'templates'/f'{k}.png') for k in catalog}
    # Validate slot definitions against actual metadata and approved image before comparison.
    expected_slots={}
    for sku,r in catalog.items():
        for i in range(r['ExpectedFacings']):
            key=(r['ShelfNumber'],r['ProductPosition']+i)
            if key in expected_slots: raise ValueError('Overlapping metadata slots')
            expected_slots[key]=sku
    if set(expected_slots)!=set((s['shelf'],s['position']) for s in cfg['slots']): raise ValueError('Geometry/metadata mismatch')
    def classify(im,b):
        p=cv2.resize(crop(im,b),(96,160),interpolation=cv2.INTER_AREA)
        scores=sorted(((score(p,t),sku) for sku,t in templates.items()),reverse=True)
        best,sku=scores[0]; margin=best-scores[1][0]
        g=cv2.cvtColor(p,cv2.COLOR_BGR2GRAY)
        edges=float(np.mean(cv2.Canny(g,45,100)>0))
        detail=float(np.mean(cv2.absdiff(g,cv2.GaussianBlur(g,(9,9),0))))
        blue,green,red=np.median(p.reshape(-1,3),axis=0)
        # Very low texture AND wood-like chromaticity, not merely failure to identify a SKU.
        wood=(12<=blue<=85 and 28<=green<=125 and 50<=red<=185 and green>1.35*blue and red>1.25*green)
        if best>=.88 and margin>=.12 and edges>=.025 and detail>=2.0: kind='PRODUCT'; observed=sku
        elif best<.45 and edges<.004 and detail<1.5 and wood: kind='EMPTY'; observed=None
        else: kind='UNKNOWN'; observed=None
        return kind,observed,round(best,4),round(margin,4),round(edges,5),round(detail,4)
    findings=[]
    for s in cfg['slots']:
        shelf,pos,b=s['shelf'],s['position'],s['box']
        sku=expected_slots[(shelf,pos)]
        e=classify(expected,b)
        if e[0]!='PRODUCT' or e[1]!=sku: raise ValueError(f'Approved image contradicts metadata at {shelf}/{pos}')
        kind,obs,best,margin,edges,detail=classify(actual,b)
        verdict='MATCH' if obs==sku else ('UNCERTAIN' if kind=='UNKNOWN' else 'MISMATCH')
        reason={'MATCH':'Expected SKU at planned position','UNCERTAIN':'Insufficient visual evidence'}.get(verdict,'Visibly empty planned position' if kind=='EMPTY' else 'Different known SKU at planned position')
        findings.append(dict(shelf=shelf,position=pos,expected_sku=sku,expected_name=catalog[sku]['ProductName'],observed_sku=obs,observed_name=catalog[obs]['ProductName'] if obs else None,observation=kind,verdict=verdict,reason=reason,template_score=best,runner_up_margin=margin,edge_density=edges,texture_detail=detail))
    counts={v:sum(f['verdict']==v for f in findings) for v in ('MATCH','MISMATCH','UNCERTAIN')}
    return dict(status='ANALYZED',display_id='DISP-CHOC-01',expected_facings=len(findings),matches=counts['MATCH'],mismatches=counts['MISMATCH'],uncertain=counts['UNCERTAIN'],missing=sum(f['observation']=='EMPTY' for f in findings),confirmed_compliance_percent=round(100*counts['MATCH']/len(findings),2),frame_anchors_passed=good,findings=findings,scope='Planned visible facings only; no extra-product scan outside planned slots, price, promo, barcode or stock-quantity verification.')

if __name__=='__main__':
    p=argparse.ArgumentParser();p.add_argument('--actual',type=Path,default=ROOT/'actual_display.jpeg');p.add_argument('--corners',nargs=8,type=float);p.add_argument('--out',type=Path);args=p.parse_args()
    data=analyze(args.actual,args.corners); result=json.dumps(data,indent=2,allow_nan=False); print(result)
    if args.out: args.out.write_text(result+'\n')
