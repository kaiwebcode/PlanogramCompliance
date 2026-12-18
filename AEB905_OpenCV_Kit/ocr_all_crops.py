import json
from pathlib import Path
import cv2
from rapidocr_onnxruntime import RapidOCR

BASE = Path(__file__).resolve().parent
ASSETS = BASE / 'assets/aeb905'
CROPS = BASE / 'crops'

layout = json.loads((ASSETS / 'layout.json').read_text())
slots = layout['expected_slots']

ocr = RapidOCR()

results = []

for slot in slots:
    sh = slot['shelf']
    pos = slot['position']
    crop_name = f"s{sh}_p{pos}.jpg"
    crop_path = CROPS / crop_name

    if not crop_path.exists():
        print(f"Missing crop: {crop_name}")
        continue

    im = cv2.imread(str(crop_path))
    res, _ = ocr(im)
    txt = " ".join([item[1] for item in res]) if res else ""

    results.append({
        'shelf': sh,
        'position': pos,
        'article_no': str(slot['article_no']),
        'product_name': slot['product_name'],
        'family': slot.get('family', ''),
        'upc': slot.get('upc', ''),
        'ocr_text': txt
    })

print(f"Processed OCR for {len(results)} product crops.")

# Print summary by shelf
for sh in range(1, 7):
    print(f"\n--- SHELF {sh} CROPS OCR ---")
    sh_results = [r for r in results if r['shelf'] == sh]
    for r in sh_results:
        print(f"S{r['shelf']}P{r['position']:02d} | Art:#{r['article_no']} | Family:{r['family']:15s} | POG: {r['product_name']}")
        print(f"        OCR Text: '{r['ocr_text']}'")

(BASE / 'crops_ocr_results.json').write_text(json.dumps(results, indent=2))
