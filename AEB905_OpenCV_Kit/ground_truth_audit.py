import json
from pathlib import Path
import cv2
import numpy as np
from rapidocr_onnxruntime import RapidOCR

BASE = Path(__file__).resolve().parent
ASSETS = BASE / 'assets/aeb905'

sku_meta = json.loads((ASSETS / 'sku_metadata.json').read_text())
layout = json.loads((ASSETS / 'layout.json').read_text())

exp_img = cv2.imread(str(ASSETS / 'expected_planogram.jpg'))
act_img = cv2.imread(str(ASSETS / 'actual_display.jpg'))

ocr = RapidOCR()

def crop_box(img, box):
    h, w = img.shape[:2]
    x1, y1, x2, y2 = box
    px1, py1 = int(round(x1 * w)), int(round(y1 * h))
    px2, py2 = int(round(x2 * w)), int(round(y2 * h))
    return img[py1:py2, px1:px2]

slots = layout['expected_slots']
print(f"Auditing {len(slots)} slots in layout.json...")

ocr_results = []

for idx, slot in enumerate(slots):
    sh = slot['shelf']
    pos = slot['position']
    art = str(slot['article_no'])
    prod_name = slot['product_name']
    box = slot['box']

    act_crop = crop_box(act_img, box)
    exp_crop = crop_box(exp_img, box)

    # Run OCR on actual crop
    res_act, _ = ocr(act_crop)
    text_act = " ".join([item[1] for item in res_act]) if res_act else ""

    # Run OCR on expected crop
    res_exp, _ = ocr(exp_crop)
    text_exp = " ".join([item[1] for item in res_exp]) if res_exp else ""

    ocr_results.append({
        'index': idx,
        'shelf': sh,
        'position': pos,
        'article_no': art,
        'product_name': prod_name,
        'family': slot.get('family', ''),
        'upc': slot.get('upc', ''),
        'act_ocr': text_act,
        'exp_ocr': text_exp
    })

print("\n--- SAMPLE OCR RESULTS FOR ACTUAL CROPS ---")
for r in ocr_results[:20]:
    print(f"S{r['shelf']}P{r['position']} | Art:{r['article_no']} | POG: {r['product_name']}")
    print(f"   ACT OCR: '{r['act_ocr']}'")
    print(f"   EXP OCR: '{r['exp_ocr']}'")

# Save full ground truth audit results to JSON
(BASE / 'ground_truth_audit.json').write_text(json.dumps(ocr_results, indent=2))
print(f"\nSaved ground truth audit to {BASE / 'ground_truth_audit.json'}")
