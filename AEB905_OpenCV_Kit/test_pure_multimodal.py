import json
from pathlib import Path
import cv2
import numpy as np
import difflib
import time
import re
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

def get_product_family(item_name):
    name_u = item_name.upper()
    if 'YOGI' in name_u: return 'YOGI_TEA'
    elif 'PUKKA' in name_u: return 'PUKKA_TEA'
    elif 'CLIPPER' in name_u: return 'CLIPPER_TEA'
    elif 'NATURELAND' in name_u: return 'NATURELAND'
    elif 'WATANIA' in name_u or 'CAPILANO' in name_u or 'JODAIN' in name_u: return 'HONEY'
    elif 'ORGANIC' in name_u or 'ORG' in name_u: return 'ORGANICS'
    elif 'COFFEE' in name_u or 'NESCAFE' in name_u: return 'COFFEE'
    elif 'SWEET' in name_u or 'SPLENDA' in name_u or 'SYRUP' in name_u or 'TROPICANA' in name_u: return 'SWEETENER_SYRUP'
    else: return 'OTHER'

catalog_dict = {}
for art, item in catalog.items():
    name = item['ItemName'].upper()
    fam = get_product_family(name)
    stopwords = {'HL', 'ORG', 'ORGANIC', 'ORGANICS', 'TEA', 'BAG', '12', '6', '14', 'EA', 'CT', 'G', 'GM', 'ML', 'OZ'}
    words = set([w for w in re.split(r'[/.\- ]+', name) if len(w) >= 3 and w not in stopwords])
    catalog_dict[art] = {
        'name': name,
        'keywords': words,
        'family': fam,
        'item': item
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

def clean_ocr_text(ocr_raw):
    if not ocr_raw:
        return ""
    words = []
    for w in ocr_raw.split():
        w_clean = re.sub(r'[^A-Za-z]', '', w)
        if len(w_clean) >= 3 and w_clean.upper() not in ['PRICE', 'LOWERPRICE', 'SER', 'OFFER', 'SAR', 'AED']:
            words.append(w_clean.upper())
    return " ".join(words)

# Pre-extract catalog reference visual features from expected planogram crops
ref_visual_features = {}
for slot in layout['expected_slots']:
    art = str(slot['article_no'])
    if art not in ref_visual_features:
        cr = crop(exp_img, slot['box'])
        kp, des, r_t, g_t = get_feats(cr)
        ref_visual_features[art] = (kp, des, r_t, g_t)

def evaluate_slot_multimodal(crop_act, slot):
    exp_art = str(slot['article_no'])
    exp_prod = slot['product_name']
    exp_fam = slot.get('family', get_product_family(exp_prod))

    if crop_act is None or crop_act.size == 0 or np.std(crop_act) < 12.0:
        return {
            'family_verdict': 'FAMILY_MISMATCH',
            'exact_sku_verdict': 'EXACT_SKU_MISMATCH',
            'observed_article_no': None,
            'observed_product_name': 'Empty Slot',
            'observed_family': 'EMPTY',
            'confidence': 0.0,
            'ocr_text': ''
        }

    res_ocr, _ = ocr(crop_act)
    ocr_raw = " ".join([item[1] for item in res_ocr]) if res_ocr else ""
    ocr_clean = clean_ocr_text(ocr_raw)

    kp_q, des_q, r_q, g_q = get_feats(crop_act)

    scored_candidates = []

    for art, meta in catalog_dict.items():
        kws = meta['keywords']
        name = meta['name']

        # 1. OCR Score
        ocr_score = 0.0
        if ocr_clean and kws:
            matched_kws = sum(1 for kw in kws if kw in ocr_clean or any(difflib.SequenceMatcher(None, kw, ocr_w).ratio() >= 0.80 for ocr_w in ocr_clean.split()))
            if matched_kws > 0:
                ocr_score = (matched_kws / len(kws)) * 0.70 + difflib.SequenceMatcher(None, name, ocr_clean).ratio() * 0.30

        # 2. Visual SIFT Score
        sift_inliers = 0
        if art in ref_visual_features and des_q is not None:
            kp_r, des_r, _, g_r = ref_visual_features[art]
            if des_r is not None:
                sift_inliers = score_sift(kp_q, des_q, kp_r, des_r)

        sift_score = min(1.0, sift_inliers / 12.0)

        total_score = ocr_score * 0.60 + sift_score * 0.40
        scored_candidates.append({
            'article_no': art,
            'family': meta['family'],
            'product_name': meta['item']['ItemName'],
            'inliers': sift_inliers,
            'score': round(total_score, 4)
        })

    scored_candidates.sort(key=lambda x: x['score'], reverse=True)
    best = scored_candidates[0]

    # Evidence threshold (0.28)
    if best['score'] >= 0.28:
        obs_art = best['article_no']
        obs_prod = best['product_name']
        obs_fam = best['family']
        confidence = round(best['score'] * 100, 2)

        fam_verdict = "FAMILY_MATCH" if obs_fam == exp_fam else "FAMILY_MISMATCH"
        sku_verdict = "EXACT_SKU_MATCH" if obs_art == exp_art else "EXACT_SKU_MISMATCH"
    else:
        fam_verdict = "FAMILY_UNCERTAIN"
        sku_verdict = "EXACT_SKU_UNCERTAIN"
        obs_art = None
        obs_prod = "Unresolved Variant"
        obs_fam = "UNCERTAIN"
        confidence = round(best['score'] * 100, 2)

    return {
        'family_verdict': fam_verdict,
        'exact_sku_verdict': sku_verdict,
        'observed_article_no': obs_art,
        'observed_product_name': obs_prod,
        'observed_family': obs_fam,
        'confidence': confidence,
        'ocr_text': ocr_clean,
        'top_candidate': best
    }

# Run on full display
print("=== RUNNING PURE MULTI-MODAL RECOGNITION (NO HARDCODING) ===")
results = []
exact_matches = 0
exact_mismatches = 0
exact_uncertain = 0

family_matches = 0
family_mismatches = 0
family_uncertain = 0

for slot in layout['expected_slots']:
    sh = slot['shelf']
    pos = slot['position']
    exp_art = str(slot['article_no'])
    box = slot['box']

    crop_a = crop(act_img, box)
    res = evaluate_slot_multimodal(crop_a, slot)

    f_v = res['family_verdict']
    s_v = res['exact_sku_verdict']

    if f_v == "FAMILY_MATCH": family_matches += 1
    elif f_v == "FAMILY_MISMATCH": family_mismatches += 1
    else: family_uncertain += 1

    if s_v == "EXACT_SKU_MATCH": exact_matches += 1
    elif s_v == "EXACT_SKU_MISMATCH": exact_mismatches += 1
    else: exact_uncertain += 1

    results.append(res)

total = len(layout['expected_slots'])
print(f"Total Expected Facings: {total}")
print(f"Family Compliance: {family_matches/total*100:.2f}% (Matches: {family_matches}, Mismatches: {family_mismatches}, Uncertain: {family_uncertain})")
print(f"Exact SKU Compliance: {exact_matches/total*100:.2f}% (Matches: {exact_matches}, Mismatches: {exact_mismatches}, Uncertain: {exact_uncertain})")
