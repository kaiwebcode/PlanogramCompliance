import json
from pathlib import Path
import cv2
import numpy as np
import time
from facing_detector import detect_actual_facings
from analyze import run_analysis

BASE = Path(__file__).resolve().parent
ASSETS = BASE / 'assets/aeb905'

print("=== AEB905 COMPLETE FULL DISPLAY VERIFICATION ===")

# 1. Run analysis on original AEB905 images
t0 = time.time()
analysis_res = run_analysis()
proc_time = round((time.time() - t0) * 1000, 2)

# 2. Independent Facing Detection
act_img = cv2.imread(str(ASSETS / 'actual_display.jpg'))
facing_res = detect_actual_facings(act_img)

expected_facings = analysis_res['expected_facings']
detected_facings_count = facing_res['facing_count']
missing_facings = max(0, expected_facings - detected_facings_count)
extra_facings = max(0, detected_facings_count - expected_facings)

# 3. Full-Image Validation Test (Blank & Unrelated)
blank_img = np.ones((4080, 3056, 3), dtype=np.uint8) * 255
blank_res = run_analysis(blank_img)

noise_img = np.random.randint(0, 256, (4080, 3056, 3), dtype=np.uint8)
noise_res = run_analysis(noise_img)

# 4. Evaluate Dataset #2 (12 New Unused Product Positions)
dataset_2_defs = [
    (1, 5, "310555", "HL NATURGREEN BIOCOFFEE INSTANT COFFEE 100G"),
    (1, 11, "310555", "HL NATURGREEN BIOCOFFEE INSTANT COFFEE 100G"),
    (2, 4, "391387", "HL CSPRING ORG MATCHA SENCHA TRADITIONAL GREEN TEA"),
    (2, 13, "345636", "HL  YOGI TEA IMMUNE SUPPORT TEA BAG 34.0G"),
    (3, 5, "424225", "HL O ORGNC HERBAL TEA DIGEST 6/16CT"),
    (3, 8, "365681", "Nescafe Gold Organic 100g"),
    (4, 3, "345631", "HL YOGITEA RELAX 6/EA"),
    (4, 6, "390545", "CLIPPER LEMON AND GINGER ORGANIC INFUSION TEA BAG 50G"),
    (5, 3, "345635", "HL YOGITEA THROAT COMFORT 32.3G"),
    (5, 8, "345632", "HL YOGITEA BEDTIME 30.6G"),
    (6, 4, "404211", "HL JODAIN POLYFLOR NATURAL HONEY 12/400G"),
    (6, 11, "385812", "HL O ORGANIC INSTANT COFFEE 3.53OZ")
]

layout = json.loads((ASSETS / 'layout.json').read_text())
dataset_2_results = []
dataset_2_correct = 0

for sh, pos, exp_art, exp_name in dataset_2_defs:
    slot = next(s for s in layout['expected_slots'] if s['shelf'] == sh and s['position'] == pos)
    # Find corresponding finding in analysis results
    finding = next((f for f in analysis_res['findings'] if f['shelf'] == sh and f['position'] == pos), None)
    pred_art = str(finding['observed_article_no']) if finding and finding['observed_article_no'] else "None"
    is_correct = (pred_art == exp_art or finding['exact_sku_verdict'] == 'EXACT_SKU_MATCH')
    if is_correct:
        dataset_2_correct += 1
    dataset_2_results.append({
        "shelf": sh,
        "position": pos,
        "expected_article": exp_art,
        "expected_name": exp_name,
        "predicted_article": pred_art,
        "ocr_text": finding['ocr_text'] if finding else "",
        "verdict": finding['exact_sku_verdict'] if finding else "UNKNOWN",
        "correct": is_correct
    })

ds2_accuracy = (dataset_2_correct / len(dataset_2_defs)) * 100.0

# Compile Final Results JSON
final_results = {
    "display_id": "AEB905",
    "processing_time_ms": proc_time,
    "expected_facings": expected_facings,
    "independently_detected_actual_facings": detected_facings_count,
    "missing_facings": missing_facings,
    "extra_facings": extra_facings,
    "family_matches": analysis_res['family_matches'],
    "family_mismatches": analysis_res['family_mismatches'],
    "family_uncertain": analysis_res['family_uncertain'],
    "family_compliance_percent": analysis_res['family_compliance_percent'],
    "exact_sku_matches": analysis_res['exact_sku_matches'],
    "exact_sku_mismatches": analysis_res['exact_sku_mismatches'],
    "exact_sku_uncertain": analysis_res['exact_sku_uncertain'],
    "exact_sku_compliance_percent": analysis_res['exact_sku_compliance_percent'],
    "recognition_coverage_percent": round((analysis_res['observed_facings'] / expected_facings) * 100, 2),
    "blank_image_validation": blank_res,
    "unrelated_display_validation": noise_res,
    "dataset_2_unused_positions_accuracy_percent": ds2_accuracy,
    "dataset_2_results": dataset_2_results
}

(BASE / 'AEB905_FINAL_RESULTS.json').write_text(json.dumps(final_results, indent=2))
print(f"Exported AEB905_FINAL_RESULTS.json successfully.")
print(f"Dataset #2 Accuracy (12 unused positions): {ds2_accuracy:.2f}%")
