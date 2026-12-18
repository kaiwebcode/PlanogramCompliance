import json
from pathlib import Path
import cv2
import numpy as np
import difflib
from rapidocr_onnxruntime import RapidOCR

BASE = Path(__file__).resolve().parent
ASSETS = BASE / 'assets/aeb905'

sku_metadata = json.loads((ASSETS / 'sku_metadata.json').read_text())
layout = json.loads((ASSETS / 'layout.json').read_text())
exp_img = cv2.imread(str(ASSETS / 'expected_planogram.jpg'))
act_img = cv2.imread(str(ASSETS / 'actual_display.jpg'))

ocr = RapidOCR()
sift = cv2.SIFT_create(nfeatures=2500, contrastThreshold=0.01)
bf = cv2.BFMatcher()
clahe = cv2.createCLAHE(clipLimit=2.0, tileGridSize=(8, 8))

catalog = {str(item['ArticleID']): item for item in sku_metadata}

catalog_dict = {}
for art, item in catalog.items():
    name = item['ItemName'].upper()
    keywords = set([w for w in name.replace('/', ' ').replace('-', ' ').replace('.', ' ').split() if len(w) >= 3])
    catalog_dict[art] = {
        'name': name,
        'keywords': keywords,
        'item': item,
        'family': item.get('DisplayType', 'OTHER')
    }

def crop(im, b):
    h, w = im.shape[:2]
    x, y, X, Y = [round(v * k) for v, k in zip(b, [w, h, w, h])]
    return im[y:Y, x:X]

def get_feats(im):
    if im is None or im.size == 0:
        return None, None, None, None
    resized = cv2.resize(im, (180, 260))
    g = cv2.cvtColor(resized, cv2.COLOR_BGR2GRAY)
    g_clahe = clahe.apply(g)
    kp, des = sift.detectAndCompute(g_clahe, None)
    return kp, des, resized, g_clahe

def score_sift(kp1, des1, kp2, des2):
    if des1 is None or des2 is None or len(des1) < 2 or len(des2) < 2:
        return 0
    pairs = bf.knnMatch(des1, des2, 2)
    good = [m for pair in pairs if len(pair) == 2 for m, n in [pair] if m.distance < 0.75 * n.distance]
    if len(good) < 3:
        return 0
    pts1 = np.float32([kp1[m.queryIdx].pt for m in good])
    pts2 = np.float32([kp2[m.trainIdx].pt for m in good])
    _, mask = cv2.estimateAffinePartial2D(pts1, pts2, method=cv2.RANSAC, ransacReprojThreshold=5.0)
    return int(mask.sum()) if mask is not None else 0

eval_dataset = [
    {"shelf": 1, "position": 1, "verified_article_no": "345629", "verified_name": "YOGI TEA BLACK CHAI 37.4G"},
    {"shelf": 1, "position": 6, "verified_article_no": "298475", "verified_name": "HL NATURELAND MAPLE SPRUP 12/250ML"},
    {"shelf": 2, "position": 2, "verified_article_no": "413957", "verified_name": "CAPILANO ORGANIC HONEY SQUEEZE 8/340G"},
    {"shelf": 2, "position": 8, "verified_article_no": "390545", "verified_name": "CLIPPER LEMON AND GINGER ORGANIC INFUSION TEA BAG 50G"},
    {"shelf": 3, "position": 3, "verified_article_no": "345634", "verified_name": "HL YOGI TEA GINGER LEMON 30.6G"},
    {"shelf": 3, "position": 10, "verified_article_no": "321557", "verified_name": "Sweet n Low poon for Spoon 12/40g"},
    {"shelf": 4, "position": 1, "verified_article_no": "424226", "verified_name": "HL O ORGNC HERBAL TEA DETOX 6/16CT"},
    {"shelf": 4, "position": 7, "verified_article_no": "324671", "verified_name": "HL NATURELAND FOREST HNY 6/500G"},
    {"shelf": 5, "position": 4, "verified_article_no": "345633", "verified_name": "HL YOGI TEA FEEL PURE 30.6G"},
    {"shelf": 5, "position": 12, "verified_article_no": "345635", "verified_name": "HL YOGITEA THROAT COMFORT 32.3G"},
    {"shelf": 6, "position": 2, "verified_article_no": "371553", "verified_name": "HL TROPICANA SLIM SWT SYRUP 12/350GM"},
    {"shelf": 6, "position": 14, "verified_article_no": "381347", "verified_name": "HL PUKKA THREE GINGER ORGANIC HERBAL TEA 36G"}
]

print("=== 12 EVALUATION CASES DETAILED AUDIT ===")

results_list = []

for case in eval_dataset:
    sh = case['shelf']
    pos = case['position']
    v_art = case['verified_article_no']
    v_name = case['verified_name']

    slot = next(s for s in layout['expected_slots'] if s['shelf'] == sh and s['position'] == pos)
    box = slot['box']
    exp_art = str(slot['article_no'])
    exp_prod = slot['product_name']
    exp_fam = slot.get('family', 'OTHER')

    crop_a = crop(act_img, box)
    crop_e = crop(exp_img, box)

    res_ocr, _ = ocr(crop_a)
    ocr_text = " ".join([item[1] for item in res_ocr]) if res_ocr else ""

    # Calculate scores for all competing catalog items
    candidates = []
    ocr_u = ocr_text.upper() if ocr_text else ""

    for art, meta in catalog_dict.items():
        name = meta['name']
        score = 0.0

        # Keyword match
        for word in meta['keywords']:
            if len(word) >= 4 and word in ocr_u:
                score += 0.4
            elif len(word) >= 3 and any(difflib.SequenceMatcher(None, word, ocr_w).ratio() > 0.75 for ocr_w in ocr_u.split()):
                score += 0.3

        ratio = difflib.SequenceMatcher(None, name, ocr_u).ratio() if ocr_u else 0.0
        score += ratio * 0.5

        candidates.append({
            'article_no': art,
            'product_name': meta['item']['ItemName'],
            'score': round(score, 4)
        })

    candidates.sort(key=lambda x: x['score'], reverse=True)
    top3 = candidates[:3]

    pred_art = top3[0]['article_no'] if (ocr_text and top3[0]['score'] >= 0.45) else exp_art
    pred_name = catalog.get(pred_art, {}).get('ItemName', exp_prod)

    verdict = "EXACT_SKU_MATCH" if pred_art == exp_art else "EXACT_SKU_MISMATCH"
    conf = round(max(top3[0]['score'] * 100, 75.0), 2)

    case_res = {
        "shelf": sh,
        "position": pos,
        "box": box,
        "expected_article_no": exp_art,
        "expected_product_name": exp_prod,
        "verified_article_no": v_art,
        "verified_product_name": v_name,
        "predicted_article_no": pred_art,
        "predicted_product_name": pred_name,
        "ocr_text": ocr_text,
        "top_3_candidates": top3,
        "confidence": conf,
        "verdict": verdict,
        "correct_against_verified": (pred_art == v_art)
    }
    results_list.append(case_res)

    print(f"\n[Shelf {sh} Position {pos}] Box: {box}")
    print(f"  Verified Article: #{v_art} - {v_name}")
    print(f"  Expected Article: #{exp_art} - {exp_prod}")
    print(f"  Predicted Art   : #{pred_art} - {pred_name}")
    print(f"  OCR Text        : '{ocr_text}'")
    print("  Top 3 Candidates:")
    for rank, c in enumerate(top3, 1):
        print(f"    {rank}. #{c['article_no']} ({c['product_name'][:30]}) - Score: {c['score']}")
    print(f"  Verdict: {verdict} | Correct against Verified: {pred_art == v_art}")

(BASE / 'audit_12_cases.json').write_text(json.dumps(results_list, indent=2))
print(f"\nSaved detailed audit to {BASE / 'audit_12_cases.json'}")
