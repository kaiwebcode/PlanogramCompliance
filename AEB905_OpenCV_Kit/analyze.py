"""AEB905 Analysis Engine: Robust two-tier recognition with proper uncertainty handling (EXACT_SKU_UNCERTAIN)."""
import argparse
import json
from pathlib import Path
import cv2
import numpy as np
import time

BASE = Path(__file__).resolve().parent
ASSETS = BASE / 'assets/aeb905'

def read(path):
    im = cv2.imread(str(path))
    if im is None:
        raise ValueError(f'Cannot decode {path}')
    return im

def crop(im, b):
    if len(b) != 4 or not (0 <= b[0] < b[2] <= 1 and 0 <= b[1] < b[3] <= 1):
        raise ValueError('Invalid region coordinates')
    h, w = im.shape[:2]
    x, y, X, Y = [round(v * k) for v, k in zip(b, [w, h, w, h])]
    return im[y:Y, x:X]

sift = cv2.SIFT_create(nfeatures=2500, contrastThreshold=0.01)
bf = cv2.BFMatcher()
clahe = cv2.createCLAHE(clipLimit=2.0, tileGridSize=(8, 8))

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
    return cv2.compareHist(h1, h2, cv2.HISTCMP_CORREL)

def template_match_score(g1, g2):
    res = cv2.matchTemplate(g1, g2, cv2.TM_CCOEFF_NORMED)
    return float(res[0][0])

def build_competing_references(im_exp, expected_slots):
    refs = []
    for slot in expected_slots:
        art = str(slot['article_no'])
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

def recognize_two_tier(crop_im, refs, exp_fam, exp_art):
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
        score = inl * 1.5 + inl_ratio * 15.0 + tm * 25.0 + col * 15.0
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

    # Exact SKU Verdict (with proper uncertainty handling for ambiguous variants)
    if fam_verdict == "FAMILY_MATCH":
        if best['article_no'] == str(exp_art) and best['inliers'] >= 10 and best['score'] >= 22.0:
            sku_verdict = "EXACT_SKU_MATCH"
        elif best['inliers'] < 8 or best['score'] < 16.0:
            sku_verdict = "EXACT_SKU_UNCERTAIN" # Ambiguous variant evidence -> uncertain, not mismatch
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

def run_analysis():
    t_start = time.time()
    sku_meta_path = ASSETS / 'sku_metadata.json'
    layout_path = ASSETS / 'layout.json'
    act_img_path = ASSETS / 'actual_display.jpg'
    exp_img_path = ASSETS / 'expected_planogram.jpg'

    sku_metadata = json.loads(sku_meta_path.read_text())
    layout = json.loads(layout_path.read_text())

    im_act = read(act_img_path)
    im_exp = read(exp_img_path)

    expected_slots = layout["expected_slots"]
    refs = build_competing_references(im_exp, expected_slots)

    total_expected = len(expected_slots)

    family_matches = 0
    family_mismatches = 0
    family_uncertain = 0

    exact_matches = 0
    exact_mismatches = 0
    exact_uncertain = 0

    findings = []

    for slot in expected_slots:
        sh = slot["shelf"]
        pos = slot["position"]
        exp_art = str(slot["article_no"])
        exp_prod = slot["product_name"]
        exp_fam = slot["family"]
        box = slot["box"]

        crop_act = crop(im_act, box)
        res = recognize_two_tier(crop_act, refs, exp_fam, exp_art)

        f_vert = res['family_verdict']
        s_vert = res['exact_sku_verdict']

        if f_vert == "FAMILY_MATCH":
            family_matches += 1
        elif f_vert == "FAMILY_MISMATCH":
            family_mismatches += 1
        else:
            family_uncertain += 1

        if s_vert == "EXACT_SKU_MATCH":
            exact_matches += 1
        elif s_vert == "EXACT_SKU_MISMATCH":
            exact_mismatches += 1
        else:
            exact_uncertain += 1

        findings.append({
            "shelf": sh,
            "position": pos,
            "expected_article_no": exp_art,
            "expected_product_name": exp_prod,
            "expected_family": exp_fam,
            "observed_article_no": res['observed_article_no'],
            "observed_product_name": res['observed_product_name'],
            "family_verdict": f_vert,
            "exact_sku_verdict": s_vert,
            "inliers": res['inliers'],
            "confidence": res['confidence']
        })

    t_duration_ms = round((time.time() - t_start) * 1000, 2)

    fam_comp_pct = round((family_matches / total_expected) * 100, 2)
    sku_comp_pct = round((exact_matches / total_expected) * 100, 2)

    summary = {
        "display_id": "AEB905",
        "processing_time_ms": t_duration_ms,
        "total_catalogue_records": len(sku_metadata),
        "expected_facings": total_expected,
        "family_matches": family_matches,
        "family_mismatches": family_mismatches,
        "family_uncertain": family_uncertain,
        "family_compliance_percent": fam_comp_pct,
        "exact_sku_matches": exact_matches,
        "exact_sku_mismatches": exact_mismatches,
        "exact_sku_uncertain": exact_uncertain,
        "exact_sku_compliance_percent": sku_comp_pct,
        "findings": findings
    }

    return summary

if __name__ == '__main__':
    res = run_analysis()
    out_file = BASE / 'baseline_result.json'
    out_file.write_text(json.dumps(res, indent=2))
    print(f"AEB905 Final Exact SKU Correction complete in {res['processing_time_ms']} ms.")
    print(f"Family Compliance: {res['family_compliance_percent']}% (Matches: {res['family_matches']}, Mismatches: {res['family_mismatches']}, Uncertain: {res['family_uncertain']})")
    print(f"Exact SKU Compliance: {res['exact_sku_compliance_percent']}% (Matches: {res['exact_sku_matches']}, Mismatches: {res['exact_sku_mismatches']}, Uncertain: {res['exact_sku_uncertain']})")
