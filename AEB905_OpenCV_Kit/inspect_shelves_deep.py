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

print(f"Catalog contains {len(sku_meta)} items.")

h_a, w_a = act_img.shape[:2]

shelf_bands_y = [
    (0.08, 0.23), # Shelf 1
    (0.23, 0.36), # Shelf 2
    (0.36, 0.48), # Shelf 3
    (0.48, 0.60), # Shelf 4
    (0.60, 0.72), # Shelf 5
    (0.72, 0.88)  # Shelf 6
]

print("\n=== OCR ON ACTUAL DISPLAY SHELF BANDS ===")
for sh_idx, (y1, y2) in enumerate(shelf_bands_y, 1):
    py1, py2 = int(y1 * h_a), int(y2 * h_a)
    shelf_crop = act_img[py1:py2, 0:w_a]
    res, _ = ocr(shelf_crop)
    if res:
        print(f"\n--- Actual Display Shelf {sh_idx} OCR (y: {y1:.2f}-{y2:.2f}) ---")
        for item in res:
            box, txt, score = item[0], item[1], float(item[2])
            if score > 0.4:
                print(f"  [{txt}] (score: {score:.2f})")
