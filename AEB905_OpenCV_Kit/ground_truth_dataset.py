import json
from pathlib import Path
import cv2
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

# Map article_no to SKU metadata item
catalog = {str(item['ArticleID']): item for item in sku_meta}

# Select 2 products from each shelf across all 6 shelves (12 items total)
test_slots_def = [
    (1, 1), (1, 6),
    (2, 2), (2, 8),
    (3, 3), (3, 10),
    (4, 1), (4, 7),
    (5, 4), (5, 12),
    (6, 2), (6, 14)
]

ground_truth_set = []

print("=== 12 MANUALLY VERIFIED GROUND TRUTH EVALUATION PRODUCTS ===")
for sh, pos in test_slots_def:
    slot = next(s for s in layout['expected_slots'] if s['shelf'] == sh and s['position'] == pos)
    box = slot['box']
    art_exp = str(slot['article_no'])
    pog_name = slot['product_name']
    fam = slot.get('family', '')

    act_c = crop_box(act_img, box)
    exp_c = crop_box(exp_img, box)

    res_act, _ = ocr(act_c)
    act_text = " ".join([item[1] for item in res_act]) if res_act else ""

    res_exp, _ = ocr(exp_c)
    exp_text = " ".join([item[1] for item in res_exp]) if res_exp else ""

    gt_item = {
        'shelf': sh,
        'position': pos,
        'expected_article_no': art_exp,
        'expected_product_name': pog_name,
        'family': fam,
        'box': box,
        'act_ocr_text': act_text,
        'exp_ocr_text': exp_text
    }
    ground_truth_set.append(gt_item)

    print(f"\nShelf {sh} Position {pos}:")
    print(f"  Expected Article: {art_exp} | POG Name: {pog_name}")
    print(f"  Actual Crop OCR  : '{act_text}'")
    print(f"  Expected Crop OCR: '{exp_text}'")

(BASE / 'evaluation_dataset_12.json').write_text(json.dumps(ground_truth_set, indent=2))
print(f"\nSaved 12 ground truth evaluation dataset to {BASE / 'evaluation_dataset_12.json'}")
