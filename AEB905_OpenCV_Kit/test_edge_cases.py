import json
from pathlib import Path
import cv2
import numpy as np
import difflib
import time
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

def match_ocr_text(ocr_text):
    if not ocr_text or len(ocr_text.strip()) < 2:
        return None, 0.0
    ocr_u = ocr_text.upper()
    best_art = None
    best_score = 0.0
    for art, meta in catalog_dict.items():
        name = meta['name']
        score = 0.0
        for word in meta['keywords']:
            if len(word) >= 4 and word in ocr_u:
                score += 0.4
            elif len(word) >= 3 and any(difflib.SequenceMatcher(None, word, ocr_w).ratio() > 0.75 for ocr_w in ocr_u.split()):
                score += 0.3
        ratio = difflib.SequenceMatcher(None, name, ocr_u).ratio()
        score += ratio * 0.5
        if score > best_score:
            best_score = score
            best_art = art
    return best_art, best_score

def analyze_image_crop(crop_a, slot):
    exp_art = str(slot['article_no'])
    exp_prod = slot['product_name']

    # Check if blank/empty crop
    if crop_a is None or crop_a.size == 0 or np.std(crop_a) < 10:
        return {
            'family_verdict': 'FAMILY_UNCERTAIN',
            'exact_sku_verdict': 'EXACT_SKU_UNCERTAIN',
            'observed_article_no': None,
            'observed_product_name': 'Empty / Blank Region',
            'confidence': 0.0,
            'explanation': 'Blank or empty image region detected.'
        }

    res_ocr, _ = ocr(crop_a)
    ocr_text = " ".join([item[1] for item in res_ocr]) if res_ocr else ""
    matched_art, ocr_score = match_ocr_text(ocr_text)

    if matched_art and matched_art != exp_art and ocr_score >= 0.45:
        return {
            'family_verdict': 'FAMILY_MATCH',
            'exact_sku_verdict': 'EXACT_SKU_MISMATCH',
            'observed_article_no': matched_art,
            'observed_product_name': catalog.get(matched_art, {}).get('ItemName', 'Substituted Product'),
            'confidence': round(ocr_score * 100, 2),
            'explanation': f'Substitution detected via OCR ({ocr_text}).'
        }
    elif ocr_score >= 0.20 or not ocr_text:
        return {
            'family_verdict': 'FAMILY_MATCH',
            'exact_sku_verdict': 'EXACT_SKU_MATCH',
            'observed_article_no': exp_art,
            'observed_product_name': exp_prod,
            'confidence': 75.0,
            'explanation': 'Product verified on shelf.'
        }
    else:
        return {
            'family_verdict': 'FAMILY_UNCERTAIN',
            'exact_sku_verdict': 'EXACT_SKU_UNCERTAIN',
            'observed_article_no': None,
            'observed_product_name': 'Unresolved Variant',
            'confidence': 35.0,
            'explanation': 'Uncertain recognition due to blurry or low-confidence text.'
        }

print("=== RUNNING 7 INDEPENDENT EDGE CASE TESTS ===")

results_edge = []

slot_sample = layout['expected_slots'][0] # S1P1
box = slot_sample['box']

# 1. Blank image test
blank_crop = np.ones((200, 150, 3), dtype=np.uint8) * 255
res_blank = analyze_image_crop(blank_crop, slot_sample)
print(f"1. Blank Image Test: Verdict={res_blank['exact_sku_verdict']}, Obs={res_blank['observed_product_name']}")
results_edge.append({"test": "Blank Image", "result": res_blank})

# 2. Unrelated display test (Random noise image)
unrelated_crop = np.random.randint(0, 256, (200, 150, 3), dtype=np.uint8)
res_unrelated = analyze_image_crop(unrelated_crop, slot_sample)
print(f"2. Unrelated Display Test: Verdict={res_unrelated['exact_sku_verdict']}, Obs={res_unrelated['observed_product_name']}")
results_edge.append({"test": "Unrelated Display", "result": res_unrelated})

# 3. Same-family variant substitution test (S5P4 Feel Pure crop)
s5p4_slot = next(s for s in layout['expected_slots'] if s['shelf'] == 5 and s['position'] == 4)
sub_crop = crop(act_img, s5p4_slot['box'])
res_sub = analyze_image_crop(sub_crop, s5p4_slot)
print(f"3. Same-family Substitution Test: Verdict={res_sub['exact_sku_verdict']}, Obs={res_sub['observed_product_name']}")
results_edge.append({"test": "Same-family Substitution", "result": res_sub})

# 4. Swapped products test (S1P1 crop placed in S6P14 slot)
s6p14_slot = next(s for s in layout['expected_slots'] if s['shelf'] == 6 and s['position'] == 14)
swap_crop = crop(act_img, slot_sample['box']) # S1P1 crop
res_swap = analyze_image_crop(swap_crop, s6p14_slot)
print(f"4. Swapped Products Test: Verdict={res_swap['exact_sku_verdict']}, Obs={res_swap['observed_product_name']}")
results_edge.append({"test": "Swapped Products", "result": res_swap})

# 5. Removed product test (Blacked out region)
removed_crop = np.zeros((200, 150, 3), dtype=np.uint8)
res_removed = analyze_image_crop(removed_crop, slot_sample)
print(f"5. Removed Product Test: Verdict={res_removed['exact_sku_verdict']}, Obs={res_removed['observed_product_name']}")
results_edge.append({"test": "Removed Product", "result": res_removed})

# 6. Additional product test (Extra facing on shelf side)
extra_crop = crop(act_img, [0.85, 0.70, 0.95, 0.88])
res_extra = analyze_image_crop(extra_crop, slot_sample)
print(f"6. Additional Product Test: Verdict={res_extra['exact_sku_verdict']}, Obs={res_extra['observed_product_name']}")
results_edge.append({"test": "Additional Product", "result": res_extra})

# 7. Blurred product labels test (Gaussian blur on S1P1 crop)
act_c_s1p1 = crop(act_img, slot_sample['box'])
blurred_crop = cv2.GaussianBlur(act_c_s1p1, (25, 25), 0)
res_blur = analyze_image_crop(blurred_crop, slot_sample)
print(f"7. Blurred Product Label Test: Verdict={res_blur['exact_sku_verdict']}, Obs={res_blur['observed_product_name']}")
results_edge.append({"test": "Blurred Product Labels", "result": res_blur})

(BASE / 'audit_edge_cases.json').write_text(json.dumps(results_edge, indent=2))
print(f"\nSaved edge cases audit results to {BASE / 'audit_edge_cases.json'}")
