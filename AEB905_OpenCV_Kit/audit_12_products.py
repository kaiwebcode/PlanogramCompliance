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

catalog_by_id = {str(item['ArticleID']): item for item in sku_meta}

def crop_box(img, box):
    h, w = img.shape[:2]
    x1, y1, x2, y2 = box
    px1, py1 = int(round(x1 * w)), int(round(y1 * h))
    px2, py2 = int(round(x2 * w)), int(round(y2 * h))
    return img[py1:py2, px1:px2]

test_positions = [
    (1, 1), (1, 6),
    (2, 2), (2, 8),
    (3, 3), (3, 10),
    (4, 1), (4, 7),
    (5, 4), (5, 12),
    (6, 2), (6, 14)
]

print("=== AUDITING 12 TEST POSITIONS ===")

for sh, pos in test_positions:
    slot = next(s for s in layout['expected_slots'] if s['shelf'] == sh and s['position'] == pos)
    art_no = str(slot['article_no'])
    pname = slot['product_name']
    fam = slot.get('family', '')
    box = slot['box']

    cat_item = catalog_by_id.get(art_no, {})

    crop_exp = crop_box(exp_img, box)
    crop_act = crop_box(act_img, box)

    res_exp, _ = ocr(crop_exp)
    res_act, _ = ocr(crop_act)

    text_exp = " ".join([item[1] for item in res_exp]) if res_exp else ""
    text_act = " ".join([item[1] for item in res_act]) if res_act else ""

    print(f"\n[Shelf {sh} Position {pos}] Box: {box}")
    print(f"  POG Slot Article: {art_no} | Name: {pname} | Family: {fam}")
    print(f"  Catalog Item    : {cat_item.get('ItemName', 'N/A')} | UPC: {cat_item.get('UpcCode', 'N/A')}")
    print(f"  POG Crop OCR    : '{text_exp}'")
    print(f"  Actual Crop OCR : '{text_act}'")

