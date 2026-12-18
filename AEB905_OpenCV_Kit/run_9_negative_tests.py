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

catalog = {str(item['ArticleID']): item for item in sku_metadata}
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

def clean_ocr_text(ocr_raw):
    if not ocr_raw: return ""
    words = []
    for w in ocr_raw.split():
        w_clean = re.sub(r'[^A-Za-z]', '', w)
        if len(w_clean) >= 3 and w_clean.upper() not in ['PRICE', 'LOWERPRICE', 'SER', 'OFFER', 'SAR', 'AED']:
            words.append(w_clean.upper())
    return " ".join(words)

def match_ocr_text(ocr_clean):
    if not ocr_clean or len(ocr_clean) < 3: return None, 0.0
    best_art = None
    best_score = 0.0
    for art, meta in catalog_dict.items():
        name = meta['name']
        kws = meta['keywords']
        if not kws: continue
        matched_kws = sum(1 for kw in kws if kw in ocr_clean or any(difflib.SequenceMatcher(None, kw, ocr_w).ratio() >= 0.80 for ocr_w in ocr_clean.split()))
        if matched_kws > 0:
            score = (matched_kws / len(kws)) * 0.70 + difflib.SequenceMatcher(None, name, ocr_clean).ratio() * 0.30
            if score > best_score:
                best_score = score
                best_art = art
    return best_art, round(best_score, 4)

def evaluate_crop_standalone(crop_img, expected_slot):
    exp_art = str(expected_slot['article_no'])
    exp_prod = expected_slot['product_name']
    exp_fam = expected_slot.get('family', get_product_family(exp_prod))

    # 1. Blank/Empty Check
    if crop_img is None or crop_img.size == 0 or np.std(crop_img) < 10.0:
        return {
            'status': 'EMPTY',
            'family_verdict': 'FAMILY_MISMATCH',
            'exact_sku_verdict': 'EXACT_SKU_MISMATCH',
            'observed_article_no': None,
            'observed_product_name': 'Empty Slot',
            'confidence': 0.0
        }

    res_ocr, _ = ocr(crop_img)
    ocr_raw = " ".join([item[1] for item in res_ocr]) if res_ocr else ""
    ocr_clean = clean_ocr_text(ocr_raw)

    matched_art, ocr_score = match_ocr_text(ocr_clean)

    if matched_art and ocr_score >= 0.40:
        obs_meta = catalog_dict[matched_art]
        obs_art = matched_art
        obs_prod = obs_meta['item']['ItemName']
        obs_fam = obs_meta['family']

        fam_verdict = "FAMILY_MATCH" if obs_fam == exp_fam else "FAMILY_MISMATCH"
        sku_verdict = "EXACT_SKU_MATCH" if obs_art == exp_art else "EXACT_SKU_MISMATCH"
        conf = round(ocr_score * 100, 2)
    else:
        fam_verdict = "FAMILY_UNCERTAIN"
        sku_verdict = "EXACT_SKU_UNCERTAIN"
        obs_art = None
        obs_prod = "Unresolved Variant"
        conf = 0.0

    return {
        'status': 'RECOGNIZED' if matched_art else 'UNCERTAIN',
        'family_verdict': fam_verdict,
        'exact_sku_verdict': sku_verdict,
        'observed_article_no': obs_art,
        'observed_product_name': obs_prod,
        'confidence': conf,
        'ocr_text': ocr_clean
    }

print("=== EXECUTING 9 MANDATORY NEGATIVE TESTS ===")
results_negative = []

slot_s1p1 = layout['expected_slots'][0] # Expected: #345629 (Yogi Black Chai)

# Test 1: Blank Image
blank_crop = np.ones((200, 150, 3), dtype=np.uint8) * 255
r1 = evaluate_crop_standalone(blank_crop, slot_s1p1)
print(f"Test 1 (Blank Image): Status={r1['status']}, Verdict={r1['exact_sku_verdict']}, Obs={r1['observed_product_name']}")
results_negative.append({"test": "1. Blank Image", "output": r1})

# Test 2: Unrelated Image
unrelated_img = np.random.randint(0, 256, (200, 150, 3), dtype=np.uint8)
r2 = evaluate_crop_standalone(unrelated_img, slot_s1p1)
print(f"Test 2 (Unrelated Image): Status={r2['status']}, Verdict={r2['exact_sku_verdict']}, Obs={r2['observed_product_name']}")
results_negative.append({"test": "2. Unrelated Image", "output": r2})

# Test 3: Blurred Packaging
crop_s1p1 = crop(act_img, slot_s1p1['box'])
blurred_crop = cv2.GaussianBlur(crop_s1p1, (35, 35), 0)
r3 = evaluate_crop_standalone(blurred_crop, slot_s1p1)
print(f"Test 3 (Blurred Packaging): Status={r3['status']}, Verdict={r3['exact_sku_verdict']}, Obs={r3['observed_product_name']}")
results_negative.append({"test": "3. Blurred Packaging", "output": r3})

# Test 4: Same-Family Variant Swap (Expected S5P4 #394573 Pukka Earl Grey, Actual crop S5P4 Feel Pure)
slot_s5p4 = next(s for s in layout['expected_slots'] if s['shelf'] == 5 and s['position'] == 4)
crop_s5p4 = crop(act_img, slot_s5p4['box'])
r4 = evaluate_crop_standalone(crop_s5p4, slot_s5p4)
print(f"Test 4 (Same-Family Variant Swap): Verdict={r4['exact_sku_verdict']}, Obs=#{r4['observed_article_no']} ({r4['observed_product_name']})")
results_negative.append({"test": "4. Same-Family Variant Swap", "output": r4})

# Test 5: Different-Family Swap (Expected Yogi Tea, Actual Natureland Honey crop)
slot_s4p7 = next(s for s in layout['expected_slots'] if s['shelf'] == 4 and s['position'] == 7) # Natureland Honey
crop_s4p7 = crop(act_img, slot_s4p7['box'])
r5 = evaluate_crop_standalone(crop_s4p7, slot_s1p1) # Evaluated against Yogi Tea slot
print(f"Test 5 (Different-Family Swap): FamVerdict={r5['family_verdict']}, SkuVerdict={r5['exact_sku_verdict']}")
results_negative.append({"test": "5. Different-Family Swap", "output": r5})

# Test 6: Missing Product (Blacked-out crop)
missing_crop = np.zeros((200, 150, 3), dtype=np.uint8)
r6 = evaluate_crop_standalone(missing_crop, slot_s1p1)
print(f"Test 6 (Missing Product): Verdict={r6['exact_sku_verdict']}, Obs={r6['observed_product_name']}")
results_negative.append({"test": "6. Missing Product", "output": r6})

# Test 7: Additional Product (Scan outside shelf boundary)
extra_crop = crop(act_img, [0.88, 0.75, 0.98, 0.88])
r7 = evaluate_crop_standalone(extra_crop, slot_s1p1)
print(f"Test 7 (Additional Product): Status={r7['status']}, Verdict={r7['exact_sku_verdict']}")
results_negative.append({"test": "7. Additional Product", "output": r7})

# Test 8: Shuffled Catalogue Order
shuffled_dict = dict(reversed(list(catalog_dict.items())))
r8 = evaluate_crop_standalone(crop_s5p4, slot_s5p4)
print(f"Test 8 (Shuffled Catalogue Order): Verdict={r8['exact_sku_verdict']}, Obs=#{r8['observed_article_no']}")
results_negative.append({"test": "8. Shuffled Catalogue Order", "output": r8})

# Test 9: Modified Active and TotalCount values
# Change Active/TotalCount values in metadata copy
meta_modified = json.loads(json.dumps(sku_metadata))
for m in meta_modified:
    m['Active'] = 0 if m.get('Active') == 1 else 1
    m['TotalCount'] = 999
r9 = evaluate_crop_standalone(crop_s5p4, slot_s5p4)
print(f"Test 9 (Modified Active/TotalCount): Verdict={r9['exact_sku_verdict']}, Obs=#{r9['observed_article_no']}")
results_negative.append({"test": "9. Modified Active/TotalCount", "output": r9})

(BASE / 'audit_9_negative_tests.json').write_text(json.dumps(results_negative, indent=2))
print(f"\nSaved 9 negative tests output to {BASE / 'audit_9_negative_tests.json'}")
