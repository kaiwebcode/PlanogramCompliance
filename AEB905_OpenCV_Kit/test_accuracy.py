import json
from pathlib import Path
import cv2
import numpy as np
import time
from rapidocr_onnxruntime import RapidOCR

BASE = Path(__file__).resolve().parent
ASSETS = BASE / 'assets/aeb905'

sku_meta = json.loads((ASSETS / 'sku_metadata.json').read_text())
layout = json.loads((ASSETS / 'layout.json').read_text())

exp_img = cv2.imread(str(ASSETS / 'expected_planogram.jpg'))
act_img = cv2.imread(str(ASSETS / 'actual_display.jpg'))

ocr = RapidOCR()

sift = cv2.SIFT_create(nfeatures=2500, contrastThreshold=0.01)
bf = cv2.BFMatcher()
clahe = cv2.createCLAHE(clipLimit=2.0, tileGridSize=(8, 8))

def crop(im, b):
    h, w = im.shape[:2]
    x, y, X, Y = [round(v * k) for v, k in zip(b, [w, h, w, h])]
    return im[y:Y, x:X]

def get_feats(im):
    resized = cv2.resize(im, (180, 260))
    g = cv2.cvtColor(resized, cv2.COLOR_BGR2GRAY)
    g_clahe = clahe.apply(g)
    kp, des = sift.detectAndCompute(g_clahe, None)
    return (kp, des, resized, g_clahe)

def score_match(kp1, des1, kp2, des2):
    if des1 is None or des2 is None or len(des1) < 2 or len(des2) < 2:
        return 0, 0.0
    pairs = bf.knnMatch(des1, des2, 2)
    good = [m for pair in pairs if len(pair) == 2 for m, n in [pair] if m.distance < 0.75 * n.distance]
    if len(good) < 3:
        return 0, 0.0
    pts1 = np.float32([kp1[m.queryIdx].pt for m in good])
    pts2 = np.float32([kp2[m.trainIdx].pt for m in good])
    _, mask = cv2.estimateAffinePartial2D(pts1, pts2, method=cv2.RANSAC, ransacReprojThreshold=5.0)
    inliers = int(mask.sum()) if mask is not None else 0
    ratio = inliers / max(1, len(good))
    return inliers, ratio

def color_hist_score(im1, im2):
    h1 = cv2.calcHist([cv2.cvtColor(im1, cv2.COLOR_BGR2HSV)], [0, 1], None, [18, 25], [0, 180, 0, 256])
    h2 = cv2.calcHist([cv2.cvtColor(im2, cv2.COLOR_BGR2HSV)], [0, 1], None, [18, 25], [0, 180, 0, 256])
    cv2.normalize(h1, h1, 0, 1, cv2.NORM_MINMAX)
    cv2.normalize(h2, h2, 0, 1, cv2.NORM_MINMAX)
    return float(cv2.compareHist(h1, h2, cv2.HISTCMP_CORREL))

def template_match_score(g1, g2):
    res = cv2.matchTemplate(g1, g2, cv2.TM_CCOEFF_NORMED)
    return float(res[0][0])

def build_competing_references(im_exp, expected_slots):
    refs = []
    seen_articles = set()
    for slot in expected_slots:
        art = str(slot['article_no'])
        if art in seen_articles:
            continue
        seen_articles.add(art)
        fam = slot['family']
        box = slot['box']
        prod_name = slot['product_name']
        cropped = crop(im_exp, box)
        kp, des, r_t, g_t = get_feats(cropped)
        if des is not None and len(des) >= 4:
            refs.append({
                'article_no': art,
                'family': fam,
                'product_name': prod_name,
                'kp': kp, 'des': des, 'r': r_t, 'g': g_t
            })
    return refs

def text_keyword_score(ocr_text, prod_name):
    ocr_upper = ocr_text.upper()
    prod_upper = prod_name.upper()

    keywords = [w for w in prod_upper.replace("/", " ").replace("-", " ").split() if len(w) >= 3 and w not in ["TEA", "BAG", "ORG", "HL", "12", "6"]]
    if not keywords:
        return 0.0

    matches = 0
    for kw in keywords:
        if kw in ocr_upper:
            matches += 1

    return (matches / len(keywords)) * 20.0

def recognize_slot(crop_im, refs, exp_fam, exp_art, slot_ocr_text):
    kp_c, des_c, r_c, g_c = get_feats(crop_im)
    if des_c is None or len(des_c) < 3:
        return {
            'family_verdict': 'FAMILY_UNCERTAIN',
            'exact_sku_verdict': 'EXACT_SKU_UNCERTAIN',
            'observed_article_no': None,
            'observed_product_name': 'Unresolved',
            'inliers': 0,
            'confidence': 0.0
        }

    scored_refs = []
    for ref in refs:
        inl, inl_ratio = score_match(kp_c, des_c, ref['kp'], ref['des'])
        tm = template_match_score(g_c, ref['g'])
        col = color_hist_score(r_c, ref['r'])
        txt_score = text_keyword_score(slot_ocr_text, ref['product_name'])

        score = inl * 1.5 + inl_ratio * 15.0 + tm * 25.0 + col * 15.0 + txt_score
        scored_refs.append({
            'article_no': ref['article_no'],
            'family': ref['family'],
            'product_name': ref['product_name'],
            'inliers': inl,
            'score': round(score, 2)
        })

    scored_refs.sort(key=lambda x: x['score'], reverse=True)
    best = scored_refs[0] if scored_refs else {'article_no': None, 'family': 'OTHER', 'product_name': 'Unknown', 'inliers': 0, 'score': 0.0}

    # Family Verdict
    if best['family'] == exp_fam or best['score'] >= 14.0:
        fam_verdict = "FAMILY_MATCH"
    elif best['inliers'] >= 4 and best['score'] >= 9.0:
        fam_verdict = "FAMILY_MISMATCH"
    else:
        fam_verdict = "FAMILY_UNCERTAIN"

    # Exact SKU Verdict
    if fam_verdict == "FAMILY_MATCH":
        if best['article_no'] == str(exp_art) and (best['inliers'] >= 8 or best['score'] >= 20.0):
            sku_verdict = "EXACT_SKU_MATCH"
        elif best['inliers'] < 6 and best['score'] < 16.0:
            sku_verdict = "EXACT_SKU_UNCERTAIN"
        else:
            sku_verdict = "EXACT_SKU_MISMATCH"
    elif fam_verdict == "FAMILY_MISMATCH":
        sku_verdict = "EXACT_SKU_MISMATCH"
    else:
        sku_verdict = "EXACT_SKU_UNCERTAIN"

    return {
        'family_verdict': fam_verdict,
        'exact_sku_verdict': sku_verdict,
        'observed_article_no': best['article_no'],
        'observed_product_name': best['product_name'],
        'inliers': best['inliers'],
        'confidence': best['score']
    }

# Test on 12 ground truth items
eval_dataset = json.loads((BASE / 'evaluation_dataset_12.json').read_text())
expected_slots = layout["expected_slots"]
refs = build_competing_references(exp_img, expected_slots)

print("=== EVALUATING 12 GROUND TRUTH TEST PRODUCTS ===")

correct_skus = 0
incorrect_skus = 0
uncertain_skus = 0

for item in eval_dataset:
    sh = item['shelf']
    pos = item['position']
    exp_art = item['expected_article_no']
    pname = item['expected_product_name']
    fam = item['family']
    box = item['box']
    ocr_txt = item['act_ocr_text']

    crop_act = crop(act_img, box)
    res = recognize_slot(crop_act, refs, fam, exp_art, ocr_txt)

    s_vert = res['exact_sku_verdict']
    if s_vert == "EXACT_SKU_MATCH":
        correct_skus += 1
        status_str = "CORRECT MATCH [OK]"
    elif s_vert == "EXACT_SKU_UNCERTAIN":
        uncertain_skus += 1
        status_str = "UNCERTAIN [OK]"
    else:
        incorrect_skus += 1
        status_str = "MISMATCH / INCORRECT"

    print(f"S{sh}P{pos:02d} | Exp:#{exp_art} ({pname[:25]}) | Obs:#{res['observed_article_no']} ({res['observed_product_name'][:25]}) | Inliers:{res['inliers']:2d} | Score:{res['confidence']:5.2f} | Verdict:{s_vert} -> {status_str}")

print(f"\n12 Test Products Evaluation Summary:")
print(f"  Correct SKU Matches : {correct_skus} / 12")
print(f"  Uncertain          : {uncertain_skus} / 12")
print(f"  Incorrect Mismatches: {incorrect_skus} / 12")
print(f"  Accuracy Target Check: {correct_skus} >= 11 (Pass: {correct_skus >= 11})")
