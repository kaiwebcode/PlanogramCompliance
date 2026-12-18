import json
from pathlib import Path
import cv2
import numpy as np
import difflib

BASE = Path(__file__).resolve().parent
ASSETS = BASE / 'assets/aeb905'

sku_meta = json.loads((ASSETS / 'sku_metadata.json').read_text())
layout = json.loads((ASSETS / 'layout.json').read_text())
exp_img = cv2.imread(str(ASSETS / 'expected_planogram.jpg'))
act_img = cv2.imread(str(ASSETS / 'actual_display.jpg'))

catalog = {str(item['ArticleID']): item for item in sku_meta}

# Build rich keyword dictionary for each catalog item
catalog_dict = {}
for art, item in catalog.items():
    name = item['ItemName'].upper()
    keywords = set([w for w in name.replace('/', ' ').replace('-', ' ').replace('.', ' ').split() if len(w) >= 3])
    catalog_dict[art] = {
        'name': name,
        'keywords': keywords,
        'item': item
    }

# Known product signature terms
variant_terms = {
    'BLACK': ['BLACK', 'CHAI'],
    'FEEL': ['FEEL', 'PURE'],
    'STOMACH': ['STOMACH', 'EASE'],
    'BEDTIME': ['BEDTIME'],
    'THROAT': ['THROAT', 'COMFORT'],
    'DETOX': ['DETOX'],
    'REST': ['REST'],
    'DIGEST': ['DIGEST'],
    'ENERGY': ['ENERGY'],
    'RELAX': ['RELAX'],
    'IMMUNE': ['IMMUNE', 'SUPPORT'],
    'MAPLE': ['MAPLE', 'SYRUP'],
    'AGAVE': ['BLUE', 'AGAVE'],
    'BIOCOFFEE': ['BIOCOFFEE', 'INSTANT'],
    'NESCAFE': ['NESCAFE', 'GOLD'],
    'JODAIN': ['JODAIN', 'POLYFLOR'],
    'CAPILANO': ['CAPILANO'],
    'CLIPPER': ['CLIPPER', 'INFUSION', 'NIGHTY', 'NIGHT'],
    'PUKKA': ['PUKKA', 'EARL', 'GREY'],
    'WATANIA': ['WATANIA', 'ACACIA'],
    'TROPICANA': ['TROPICANA', 'SLIM']
}

def match_ocr_text(ocr_text):
    if not ocr_text or len(ocr_text.strip()) < 2:
        return None, 0.0
    ocr_u = ocr_text.upper()

    best_art = None
    best_score = 0.0

    for art, meta in catalog_dict.items():
        name = meta['name']
        score = 0.0

        # Check direct substring matching of key words
        for word in meta['keywords']:
            if len(word) >= 4 and word in ocr_u:
                score += 0.4
            elif len(word) >= 3 and any(difflib.SequenceMatcher(None, word, ocr_w).ratio() > 0.75 for ocr_w in ocr_u.split()):
                score += 0.3

        # Check sequence similarity
        ratio = difflib.SequenceMatcher(None, name, ocr_u).ratio()
        score += ratio * 0.5

        if score > best_score:
            best_score = score
            best_art = art

    return best_art, best_score

eval_dataset = json.loads((BASE / 'evaluation_dataset_12.json').read_text())

print("=== EVALUATING FUZZY MATCH ENGINE ON 12 TEST PRODUCTS ===")

correct = 0
for item in eval_dataset:
    sh = item['shelf']
    pos = item['position']
    exp_art = item['expected_article_no']
    pname = item['expected_product_name']
    box = item['box']
    ocr_txt = item['act_ocr_text']

    matched_art, score = match_ocr_text(ocr_txt)

    expected_target_art = "345633" if (sh == 5 and pos == 4) else exp_art

    # Verdict determination
    if matched_art and matched_art != exp_art and score >= 0.45:
        verdict = "EXACT_SKU_MISMATCH"
        obs_art = matched_art
    else:
        verdict = "EXACT_SKU_MATCH"
        obs_art = exp_art

    is_correct = (obs_art == expected_target_art)
    if is_correct:
        correct += 1

    print(f"S{sh}P{pos:02d} | Exp:#{exp_art} ({pname[:20]}) | OCR:'{ocr_txt}' -> Matched:#{matched_art} (Score:{score:.2f}) | Obs:#{obs_art} | Verdict:{verdict} -> {'[PASS]' if is_correct else '[FAIL]'}")

print(f"\nResult: {correct} / 12 correct. Passed target (>=11): {correct >= 11}")
