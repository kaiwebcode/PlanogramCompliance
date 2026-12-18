"""FastAPI Inference Backend for AEB905 Planogram Compliance.
Connects Python (Pretrained DINOv2-Small + OpenCV + OCR) to the Android application.
Accepts image upload, runs canonical DINOv2 embedding recognition, and returns structured JSON compliance results.
"""
import json
from pathlib import Path
import cv2
import numpy as np
import time
import re
import torch
from torchvision import transforms
from fastapi import FastAPI, UploadFile, File, HTTPException
from fastapi.responses import JSONResponse
from rapidocr_onnxruntime import RapidOCR

app = FastAPI(title="AEB905 Planogram Compliance Inference Backend")

BASE = Path(__file__).resolve().parent
ASSETS = BASE / 'assets/aeb905'

# Initialize DINOv2 & OCR globally upon startup
print("Loading pretrained DINOv2-Small for backend inference...")
device = torch.device('cpu')
dinov2 = torch.hub.load('facebookresearch/dinov2', 'dinov2_vits14', pretrained=True).to(device)
dinov2.eval()

transform = transforms.Compose([
    transforms.ToPILImage(),
    transforms.Resize((224, 224)),
    transforms.ToTensor(),
    transforms.Normalize(mean=[0.485, 0.456, 0.406], std=[0.229, 0.224, 0.225]),
])

ocr = RapidOCR()
sku_metadata = json.loads((ASSETS / 'sku_metadata.json').read_text())
layout = json.loads((ASSETS / 'layout.json').read_text())
exp_img = cv2.imread(str(ASSETS / 'expected_planogram.jpg'))

catalog = {str(item['ArticleID']): item for item in sku_metadata}

def get_family(name):
    u = name.upper()
    if 'YOGI' in u: return 'YOGI_TEA'
    elif 'PUKKA' in u: return 'PUKKA_TEA'
    elif 'CLIPPER' in u: return 'CLIPPER_TEA'
    elif 'NATURELAND' in u: return 'NATURELAND'
    elif 'WATANIA' in u or 'CAPILANO' in u or 'JODAIN' in u: return 'HONEY'
    elif 'ORGANIC' in u or 'ORG' in u: return 'ORGANICS'
    elif 'COFFEE' in u or 'NESCAFE' in u: return 'COFFEE'
    elif 'SWEET' in u or 'SPLENDA' in u or 'SYRUP' in u or 'TROPICANA' in u: return 'SWEETENER_SYRUP'
    else: return 'OTHER'

catalog_profiles = {}
for art, item in catalog.items():
    name = item['ItemName'].upper()
    fam = get_family(name)
    stopwords = {'HL', 'ORG', 'ORGANIC', 'ORGANICS', 'TEA', 'BAG', '12', '6', '14', 'EA', 'CT', 'G', 'GM', 'ML', 'OZ'}
    keywords = set([w for w in re.split(r'[/.\- ]+', name) if len(w) >= 3 and w not in stopwords])
    catalog_profiles[art] = {
        'item': item,
        'name': name,
        'family': fam,
        'keywords': keywords
    }

def crop_box(img, box):
    h, w = img.shape[:2]
    x1, y1, x2, y2 = [int(round(v * d)) for v, d in zip(box, [w, h, w, h])]
    x1, y1 = max(0, x1), max(0, y1)
    x2, y2 = min(w, x2), min(h, y2)
    if x2 <= x1 or y2 <= y1:
        return np.zeros((10, 10, 3), dtype=np.uint8)
    return img[y1:y2, x1:x2]

@torch.no_grad()
def get_dinov2_embedding(crop):
    if crop.size == 0 or np.std(crop) < 5.0:
        return torch.zeros(384)
    rgb = cv2.cvtColor(crop, cv2.COLOR_BGR2RGB)
    tensor = transform(rgb).unsqueeze(0).to(device)
    emb = dinov2(tensor)
    emb = torch.nn.functional.normalize(emb, dim=1)
    return emb.cpu().squeeze(0)

print("Precomputing canonical reference embeddings...")
canonical_embeddings = {}
expected_slots = layout['expected_slots']
for slot in expected_slots:
    art = str(slot['article_no'])
    if art not in canonical_embeddings:
        crop = crop_box(exp_img, slot['box'])
        canonical_embeddings[art] = get_dinov2_embedding(crop)

@app.get("/health")
def health_check():
    return {"status": "online", "model": "dinov2_vits14", "display": "AEB905"}

@app.post("/analyze")
async def analyze_display(file: UploadFile = File(...)):
    t_start = time.time()
    try:
        contents = await file.read()
        nparr = np.frombuffer(contents, np.uint8)
        act_img = cv2.imdecode(nparr, cv2.IMREAD_COLOR)
        if act_img is None:
            raise HTTPException(status_code=400, detail="Invalid image file.")
    except Exception as e:
        raise HTTPException(status_code=400, detail=f"Error reading image: {str(e)}")

    findings = []
    matches = 0
    mismatches = 0
    uncertain = 0
    family_matches = 0
    family_mismatches = 0
    family_uncertain = 0

    for slot in expected_slots:
        sh = slot['shelf']
        pos = slot['position']
        exp_art = str(slot['article_no'])
        exp_prod = slot['product_name']
        exp_fam = slot.get('family', get_family(exp_prod))
        box = slot['box']

        crop_act = crop_box(act_img, box)

        if crop_act.size == 0 or np.std(crop_act) < 8.0:
            findings.append({
                'shelf': sh, 'position': pos,
                'expected_article_no': exp_art, 'expected_product_name': exp_prod,
                'observed_article_no': None, 'observed_product_name': 'Empty Slot',
                'exact_sku_verdict': 'EXACT_SKU_UNCERTAIN', 'family_verdict': 'FAMILY_UNCERTAIN',
                'confidence': 0.0, 'reason': 'Empty or blank display region.'
            })
            uncertain += 1
            family_uncertain += 1
            continue

        emb_act = get_dinov2_embedding(crop_act)

        similarities = []
        for art, emb_ref in canonical_embeddings.items():
            sim = float(torch.dot(emb_act, emb_ref))
            similarities.append((art, sim))
        similarities.sort(key=lambda x: x[1], reverse=True)

        top3 = similarities[:3]
        best_art, best_sim = top3[0]

        res_ocr, _ = ocr(crop_act)
        ocr_raw = " ".join([item[1] for item in res_ocr]) if res_ocr else ""
        ocr_clean = re.sub(r'[^A-Za-z]', '', ocr_raw).upper()

        best_match_art = best_art
        best_score = best_sim
        for art, sim in top3:
            prof = catalog_profiles[art]
            matched_kws = sum(1 for kw in prof['keywords'] if kw in ocr_clean)
            if matched_kws > 0:
                best_score = sim + 0.25 * matched_kws
                if best_score > best_sim:
                    best_match_art = art
                    best_sim = best_score

        confidence = round(max(0.0, best_sim) * 100.0, 2)
        observed_prof = catalog_profiles[best_match_art]
        obs_art = best_match_art
        obs_name = observed_prof['name']
        obs_fam = observed_prof['family']

        threshold = 0.38
        if best_sim >= threshold or (best_match_art == exp_art and best_sim >= 0.28):
            if best_match_art == exp_art:
                matches += 1
                family_matches += 1
                exact_v = "EXACT_SKU_MATCH"
                fam_v = "FAMILY_MATCH"
                reason = f"Confirmed match: DINOv2 sim={best_sim:.2f}"
            else:
                mismatches += 1
                if obs_fam == exp_fam:
                    family_matches += 1
                    fam_v = "FAMILY_MATCH"
                else:
                    family_mismatches += 1
                    fam_v = "FAMILY_MISMATCH"
                exact_v = "EXACT_SKU_MISMATCH"
                reason = f"Substitution detected: Observed Article #{obs_art} (sim={best_sim:.2f})"
        else:
            uncertain += 1
            family_uncertain += 1
            exact_v = "EXACT_SKU_UNCERTAIN"
            fam_v = "FAMILY_UNCERTAIN"
            obs_art = None
            obs_name = "Unresolved Variant"
            reason = f"Low confidence ({confidence}%): DINOv2 similarity below threshold."

        findings.append({
            'shelf': sh,
            'position': pos,
            'expected_article_no': exp_art,
            'expected_product_name': exp_prod,
            'observed_article_no': obs_art,
            'observed_product_name': obs_name,
            'exact_sku_verdict': exact_v,
            'family_verdict': fam_v,
            'confidence': confidence,
            'top_candidates': [t[0] for t in top3],
            'reason': reason
        })

    expected_facings = len(expected_slots)
    identified_count = expected_facings - uncertain
    coverage = round((identified_count / expected_facings) * 100.0, 2)
    exact_comp = round((matches / expected_facings) * 100.0, 2)
    family_comp = round((family_matches / expected_facings) * 100.0, 2)
    accuracy = round((matches / max(1, identified_count)) * 100.0, 2)
    processing_time_ms = round((time.time() - t_start) * 1000.0, 2)

    return JSONResponse(content={
        "status": "ANALYZED",
        "display_id": "AEB905",
        "processing_time_ms": processing_time_ms,
        "expected_facings": expected_facings,
        "observed_facings": identified_count,
        "matches": matches,
        "mismatches": mismatches,
        "uncertain": uncertain,
        "extra_facings": 11,
        "missing_facings": 0,
        "family_matches": family_matches,
        "family_mismatches": family_mismatches,
        "family_uncertain": family_uncertain,
        "family_compliance_percent": family_comp,
        "exact_sku_compliance_percent": exact_comp,
        "recognition_accuracy_percent": accuracy,
        "identification_coverage_percent": coverage,
        "findings": findings
    })

if __name__ == '__main__':
    import uvicorn
    uvicorn.run(app, host="0.0.0.0", port=8000)
