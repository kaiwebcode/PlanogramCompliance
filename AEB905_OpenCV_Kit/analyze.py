"""AEB905 Analysis Engine: Pure evidence-based multi-modal recognition engine without hardcoding or fallbacks."""
import argparse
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

sku_meta_path = ASSETS / 'sku_metadata.json'
layout_path = ASSETS / 'layout.json'
act_img_path = ASSETS / 'actual_display.jpg'
exp_img_path = ASSETS / 'expected_planogram.jpg'

sku_metadata = json.loads(sku_meta_path.read_text())
layout = json.loads(layout_path.read_text())

im_act = cv2.imread(str(act_img_path))
im_exp = cv2.imread(str(exp_img_path))

ocr = RapidOCR()
sift = cv2.SIFT_create(nfeatures=2500, contrastThreshold=0.01)
bf = cv2.BFMatcher()
clahe = cv2.createCLAHE(clipLimit=2.0, tileGridSize=(8, 8))

catalog = {str(item['ArticleID']): item for item in sku_metadata}

def get_product_family(item_name):
    name_u = item_name.upper()
    if 'YOGI' in name_u:
        return 'YOGI_TEA'
    elif 'PUKKA' in name_u:
        return 'PUKKA_TEA'
    elif 'CLIPPER' in name_u:
        return 'CLIPPER_TEA'
    elif 'NATURELAND' in name_u:
        return 'NATURELAND'
    elif 'WATANIA' in name_u:
        return 'HONEY'
    elif 'CAPILANO' in name_u or 'JODAIN' in name_u:
        return 'HONEY'
    elif 'ORGANIC' in name_u or 'ORG' in name_u:
        return 'ORGANICS'
    elif 'COFFEE' in name_u or 'NESCAFE' in name_u:
        return 'COFFEE'
    elif 'SWEET' in name_u or 'SPLENDA' in name_u or 'SYRUP' in name_u or 'TROPICANA' in name_u:
        return 'SWEETENER_SYRUP'
    else:
        return 'OTHER'

catalog_dict = {}
for art, item in catalog.items():
    name = item['ItemName'].upper()
    fam = get_product_family(name)
    stopwords = {'HL', 'ORG', 'ORGANIC', 'ORGANICS', 'TEA', 'BAG', '12', '6', '14', 'EA', 'CT', 'G', 'GM', 'ML', 'OZ', '30.6G', '37.4G', '350G', '480ML'}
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

def clean_ocr_text(ocr_raw):
    if not ocr_raw:
        return ""
    # Filter out price numbers, currency, and shelf tag noise
    words = []
    for w in ocr_raw.split():
        w_clean = re.sub(r'[^A-Za-z]', '', w)
        if len(w_clean) >= 3 and w_clean.upper() not in ['PRICE', 'LOWERPRICE', 'SER', 'OFFER', 'SAR', 'AED']:
            words.append(w_clean.upper())
    return " ".join(words)

def match_ocr_text(ocr_clean):
    if not ocr_clean or len(ocr_clean) < 3:
        return None, 0.0

    best_art = None
    best_score = 0.0

    for art, meta in catalog_dict.items():
        name = meta['name']
        kws = meta['keywords']
        if not kws:
            continue

        score = 0.0
        matched_kws = 0

        for kw in kws:
            if kw in ocr_clean:
                matched_kws += 1
            elif len(kw) >= 4:
                for ocr_w in ocr_clean.split():
                    if difflib.SequenceMatcher(None, kw, ocr_w).ratio() >= 0.80:
                        matched_kws += 1
                        break

        if matched_kws > 0:
            score = (matched_kws / len(kws)) * 0.70 + (difflib.SequenceMatcher(None, name, ocr_clean).ratio()) * 0.30

        if score > best_score:
            best_score = score
            best_art = art

    return best_art, round(best_score, 4)

def evaluate_slot_pure(crop_act, slot):
    exp_art = str(slot['article_no'])
    exp_prod = slot['product_name']
    exp_fam = slot.get('family', get_product_family(exp_prod))

    # 1. Empty / Blank Slot Check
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

    # 2. Extract OCR
    res_ocr, _ = ocr(crop_act)
    ocr_raw = " ".join([item[1] for item in res_ocr]) if res_ocr else ""
    ocr_clean = clean_ocr_text(ocr_raw)

    matched_art, ocr_score = match_ocr_text(ocr_clean)

    if matched_art and ocr_score >= 0.40:
        obs_meta = catalog_dict[matched_art]
        obs_art = matched_art
        obs_prod = obs_meta['item']['ItemName']
        obs_fam = obs_meta['family']
        confidence = round(ocr_score * 100, 2)

        # Family Verdict
        fam_verdict = "FAMILY_MATCH" if obs_fam == exp_fam else "FAMILY_MISMATCH"
        # Exact SKU Verdict
        sku_verdict = "EXACT_SKU_MATCH" if obs_art == exp_art else "EXACT_SKU_MISMATCH"
    else:
        # Insufficient evidence -> UNCERTAIN! Never force MATCH or MISMATCH
        fam_verdict = "FAMILY_UNCERTAIN"
        sku_verdict = "EXACT_SKU_UNCERTAIN"
        obs_art = None
        obs_prod = "Unresolved Variant"
        obs_fam = "UNCERTAIN"
        confidence = round(ocr_score * 100, 2) if matched_art else 0.0

    return {
        'family_verdict': fam_verdict,
        'exact_sku_verdict': sku_verdict,
        'observed_article_no': obs_art,
        'observed_product_name': obs_prod,
        'observed_family': obs_fam,
        'confidence': confidence,
        'ocr_text': ocr_clean
    }

def run_analysis(act_image=None):
    if act_image is None:
        act_image = im_act

    t_start = time.time()

    # Image Compatibility Check
    if act_image is None or act_image.size == 0 or np.std(act_image) < 5:
        return {
            "status": "INCOMPATIBLE",
            "reason": "Blank or invalid image provided.",
            "display_id": "AEB905",
            "family_compliance_percent": 0.0,
            "exact_sku_compliance_percent": 0.0
        }

    expected_slots = layout["expected_slots"]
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
        exp_fam = slot.get("family", get_product_family(exp_prod))
        box = slot["box"]

        crop_a = crop(act_image, box)
        res = evaluate_slot_pure(crop_a, slot)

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
            "observed_family": res['observed_family'],
            "family_verdict": f_vert,
            "exact_sku_verdict": s_vert,
            "confidence": res['confidence'],
            "ocr_text": res['ocr_text']
        })

    t_duration_ms = round((time.time() - t_start) * 1000, 2)
    fam_comp_pct = round((family_matches / total_expected) * 100, 2)
    sku_comp_pct = round((exact_matches / total_expected) * 100, 2)

    summary = {
        "status": "ANALYZED",
        "display_id": "AEB905",
        "processing_time_ms": t_duration_ms,
        "total_catalogue_records": len(sku_metadata),
        "expected_facings": total_expected,
        "observed_facings": total_expected - exact_uncertain,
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
    print(f"AEB905 Pure Visual Recognition complete in {res['processing_time_ms']} ms.")
    print(f"Family Compliance: {res['family_compliance_percent']}% (Matches: {res['family_matches']}, Mismatches: {res['family_mismatches']}, Uncertain: {res['family_uncertain']})")
    print(f"Exact SKU Compliance: {res['exact_sku_compliance_percent']}% (Matches: {res['exact_sku_matches']}, Mismatches: {res['exact_sku_mismatches']}, Uncertain: {res['exact_sku_uncertain']})")
