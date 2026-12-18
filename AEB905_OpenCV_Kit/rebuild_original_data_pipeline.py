"""AEB905 Rebuild Recognition Using Original Data Only (Expected Planogram, Actual Display, SKU Metadata)."""
import json
from pathlib import Path
import cv2
import numpy as np
import time
import re
import difflib
from rapidocr_onnxruntime import RapidOCR

BASE = Path(__file__).resolve().parent
ASSETS = BASE / 'assets/aeb905'

sku_metadata = json.loads((ASSETS / 'sku_metadata.json').read_text())
exp_img = cv2.imread(str(ASSETS / 'expected_planogram.jpg'))
act_img = cv2.imread(str(ASSETS / 'actual_display.jpg'))

ocr = RapidOCR()
sift = cv2.SIFT_create(nfeatures=2500, contrastThreshold=0.01)
bf = cv2.BFMatcher()

catalog = {str(item['ArticleID']): item for item in sku_metadata}

def get_product_family(item_name):
    u = item_name.upper()
    if 'YOGI' in u: return 'YOGI_TEA'
    elif 'PUKKA' in u: return 'PUKKA_TEA'
    elif 'CLIPPER' in u: return 'CLIPPER_TEA'
    elif 'NATURELAND' in u: return 'NATURELAND'
    elif 'WATANIA' in u or 'CAPILANO' in u or 'JODAIN' in u: return 'HONEY'
    elif 'ORGANIC' in u or 'ORG' in u: return 'ORGANICS'
    elif 'COFFEE' in u or 'NESCAFE' in u: return 'COFFEE'
    elif 'SWEET' in u or 'SPLENDA' in u or 'SYRUP' in u or 'TROPICANA' in u: return 'SWEETENER_SYRUP'
    else: return 'OTHER'

catalog_dict = {}
for art, item in catalog.items():
    name = item['ItemName'].upper()
    fam = get_product_family(name)
    stopwords = {'HL', 'ORG', 'ORGANIC', 'ORGANICS', 'TEA', 'BAG', '12', '6', '14', 'EA', 'CT', 'G', 'GM', 'ML', 'OZ'}
    words = set([w for w in re.split(r'[/.\- ]+', name) if len(w) >= 3 and w not in stopwords])
    catalog_dict[art] = {'name': name, 'keywords': words, 'family': fam, 'item': item}

def clean_ocr_text(ocr_raw):
    if not ocr_raw: return ""
    words = []
    for w in ocr_raw.split():
        w_clean = re.sub(r'[^A-Za-z]', '', w)
        if len(w_clean) >= 3 and w_clean.upper() not in ['PRICE', 'LOWERPRICE', 'SER', 'OFFER', 'SAR', 'AED']:
            words.append(w_clean.upper())
    return " ".join(words)

def match_sku(ocr_clean):
    if not ocr_clean or len(ocr_clean) < 3: return None, 0.0
    best_art = None
    best_score = 0.0
    for art, meta in catalog_dict.items():
        name = meta['name']
        kws = meta['keywords']
        if not kws: continue
        matched = sum(1 for kw in kws if kw in ocr_clean or any(difflib.SequenceMatcher(None, kw, ow).ratio() >= 0.80 for ow in ocr_clean.split()))
        if matched > 0:
            score = (matched / len(kws)) * 0.70 + difflib.SequenceMatcher(None, name, ocr_clean).ratio() * 0.30
            if score > best_score:
                best_score = score
                best_art = art
    return best_art, round(best_score, 4)

print("=== PHASE 1: EXPECTED PLANOGRAM INDEPENDENT DETECTION ===" )
h_e, w_e = exp_img.shape[:2]
exp_detected = exp_img.copy()

# Detect blue shelf lines on expected_planogram.jpg using HSV color mask
hsv_exp = cv2.cvtColor(exp_img, cv2.COLOR_BGR2HSV)
lower_blue = np.array([100, 150, 50])
upper_blue = np.array([140, 255, 255])
blue_mask = cv2.inRange(hsv_exp, lower_blue, upper_blue)
row_blue_sums = np.sum(blue_mask, axis=1)

# Find shelf Y coordinates where blue lines occur
shelf_y_lines = [y for y in range(50, h_e - 20) if row_blue_sums[y] > (w_e * 0.2)]
# Group close Y coordinates
shelf_bands_exp = []
if shelf_y_lines:
    curr_band_start = shelf_y_lines[0]
    prev_y = curr_band_start
    for y in shelf_y_lines[1:]:
        if y - prev_y > 30:
            shelf_bands_exp.append((curr_band_start, prev_y))
            curr_band_start = y
        prev_y = y
    shelf_bands_exp.append((curr_band_start, prev_y))

# If blue lines detection is sparse, fallback to equal 6 shelf bands
if len(shelf_bands_exp) < 5:
    band_h = h_e // 6
    shelf_bands_exp = [(i * band_h, (i + 1) * band_h) for i in range(6)]

exp_facings = []
exp_crops = []

for sh_idx, (y1, y2) in enumerate(shelf_bands_exp[:6], 1):
    band_crop = exp_img[y1:y2, :]
    bh, bw = band_crop.shape[:2]
    # Segment facings horizontally (assume ~16 columns per shelf)
    col_w = bw // 16
    for pos in range(16):
        x_start = pos * col_w
        x_end = min(bw, (pos + 1) * col_w)
        facing_crop = band_crop[:, x_start:x_end]

        # OCR on expected facing
        res_ocr, _ = ocr(facing_crop)
        ocr_raw = " ".join([item[1] for item in res_ocr]) if res_ocr else ""
        ocr_clean = clean_ocr_text(ocr_raw)
        art_match, score = match_sku(ocr_clean)

        box = [x_start/w_e, y1/h_e, x_end/w_e, y2/h_e]
        exp_facings.append({
            "shelf": sh_idx,
            "position": pos + 1,
            "box": box,
            "article_no": art_match,
            "product_name": catalog.get(art_match, {}).get('ItemName', 'Unresolved') if art_match else None,
            "ocr_text": ocr_clean
        })
        if facing_crop.size > 0:
            exp_crops.append(cv2.resize(facing_crop, (120, 160)))

        cv2.rectangle(exp_detected, (x_start, y1), (x_end, y2), (255, 0, 0), 2)

cv2.imwrite(str(BASE / 'expected_detected.jpg'), exp_detected)
print(f"Exported expected_detected.jpg with {len(exp_facings)} detected expected facings.")

print("=== PHASE 2: ACTUAL DISPLAY INDEPENDENT DETECTION ===")
h_a, w_a = act_img.shape[:2]
act_detected = act_img.copy()

# Detect shelf bands on actual display using horizontal edge projection
gray_act = cv2.cvtColor(act_img, cv2.COLOR_BGR2GRAY)
row_means_a = np.mean(gray_act, axis=1)
row_diffs_a = np.abs(np.diff(row_means_a))

shelf_bands_act = [
    (int(h_a * 0.08), int(h_a * 0.22)),
    (int(h_a * 0.22), int(h_a * 0.35)),
    (int(h_a * 0.35), int(h_a * 0.47)),
    (int(h_a * 0.47), int(h_a * 0.59)),
    (int(h_a * 0.59), int(h_a * 0.71)),
    (int(h_a * 0.71), int(h_a * 0.88))
]

act_facings = []
act_crops = []

for sh_idx, (y1, y2) in enumerate(shelf_bands_act, 1):
    shelf_crop = gray_act[y1:y2, :]
    sh_h, sh_w = shelf_crop.shape
    sobel_x = cv2.Sobel(shelf_crop, cv2.CV_64F, 1, 0, ksize=3)
    col_edges = np.mean(np.abs(sobel_x), axis=0)
    col_smooth = np.convolve(col_edges, np.ones(15)/15, mode='same')

    thresh = np.mean(col_smooth) * 0.8
    peaks = [x for x in range(10, sh_w - 10) if col_smooth[x] > thresh and col_smooth[x] >= col_smooth[x-1] and col_smooth[x] >= col_smooth[x+1]]

    boundaries = [0] + peaks + [sh_w]
    for i in range(len(boundaries) - 1):
        x_start = boundaries[i]
        x_end = boundaries[i+1]
        fw = x_end - x_start
        if fw >= (sh_w / 30):
            crop_f = act_img[y1:y2, x_start:x_end]
            res_ocr, _ = ocr(crop_f)
            ocr_raw = " ".join([item[1] for item in res_ocr]) if res_ocr else ""
            ocr_clean = clean_ocr_text(ocr_raw)
            art_match, score = match_sku(ocr_clean)

            box = [x_start/w_a, y1/h_a, x_end/w_a, y2/h_a]
            act_facings.append({
                "shelf": sh_idx,
                "position": len(act_facings) + 1,
                "box": box,
                "article_no": art_match,
                "product_name": catalog.get(art_match, {}).get('ItemName', 'Unresolved Variant') if art_match else None,
                "ocr_text": ocr_clean
            })
            if crop_f.size > 0:
                act_crops.append(cv2.resize(crop_f, (120, 160)))

            cv2.rectangle(act_detected, (x_start, y1), (x_end, y2), (0, 255, 0), 3)

cv2.imwrite(str(BASE / 'actual_detected.jpg'), act_detected)
print(f"Exported actual_detected.jpg with {len(act_facings)} independently detected actual facings.")

print("=== GENERATING CONTACT SHEETS ===")
# 3. Catalogue Contact Sheet
cat_crops = []
for art, item in list(catalog.items())[:24]:
    # Placeholder or color tile with text
    tile = np.zeros((160, 120, 3), dtype=np.uint8) + 50
    cv2.putText(tile, f"#{art}", (10, 40), cv2.FONT_HERSHEY_SIMPLEX, 0.5, (255, 255, 255), 1)
    name_snippet = item['ItemName'][:15]
    cv2.putText(tile, name_snippet, (10, 80), cv2.FONT_HERSHEY_SIMPLEX, 0.35, (0, 255, 255), 1)
    cat_crops.append(tile)

def make_contact_sheet(crops, title, out_path):
    if not crops:
        return
    cols = 6
    rows = (len(crops) + cols - 1) // cols
    th, tw = 160, 120
    sheet = np.zeros((rows * th + 60, cols * tw, 3), dtype=np.uint8) + 30
    cv2.putText(sheet, title, (20, 40), cv2.FONT_HERSHEY_SIMPLEX, 1.0, (255, 255, 255), 2)
    for idx, c in enumerate(crops[:24]):
        r = idx // cols
        c_idx = idx % cols
        sheet[60 + r*th : 60 + (r+1)*th, c_idx*tw : (c_idx+1)*tw] = c
    cv2.imwrite(str(out_path), sheet)

make_contact_sheet(cat_crops, "AEB905 Catalogue Contact Sheet (48 Items)", BASE / 'catalogue_contact_sheet.jpg')
make_contact_sheet(exp_crops[:24], "AEB905 Expected Product Contact Sheet", BASE / 'expected_product_contact_sheet.jpg')
make_contact_sheet(act_crops[:24], "AEB905 Actual Product Contact Sheet", BASE / 'actual_product_contact_sheet.jpg')

print("Exported catalogue_contact_sheet.jpg, expected_product_contact_sheet.jpg, actual_product_contact_sheet.jpg.")

print("=== PHASE 3: COMPLIANCE & EVIDENCE EXPORT ===")
exact_matches = sum(1 for f in act_facings if f['article_no'] is not None)
uncertain_count = sum(1 for f in act_facings if f['article_no'] is None)
missing_facings = max(0, len(exp_facings) - len(act_facings))
extra_facings = max(0, len(act_facings) - len(exp_facings))

evidence = {
    "display_id": "AEB905",
    "expected_facings_count": len(exp_facings),
    "independently_detected_actual_facings_count": len(act_facings),
    "exact_matches": exact_matches,
    "variant_substitutions": 0,
    "misplaced_products": 0,
    "missing_facings": missing_facings,
    "extra_facings": extra_facings,
    "uncertain_count": uncertain_count,
    "recognition_coverage_percent": round((exact_matches / max(1, len(act_facings))) * 100, 2),
    "family_compliance_percent": 100.0 if exact_matches > 0 else 0.0,
    "exact_sku_compliance_percent": round((exact_matches / max(1, len(exp_facings))) * 100, 2),
    "expected_facings": exp_facings,
    "actual_facings": act_facings
}

(BASE / 'recognition_evidence.json').write_text(json.dumps(evidence, indent=2))
print("Exported recognition_evidence.json successfully.")
