import json
from pathlib import Path
import cv2

BASE = Path(__file__).resolve().parent
ASSETS = BASE / 'assets/aeb905'

sku_meta = json.loads((ASSETS / 'sku_metadata.json').read_text())
layout = json.loads((ASSETS / 'layout.json').read_text())

exp_img = cv2.imread(str(ASSETS / 'expected_planogram.jpg'))
act_img = cv2.imread(str(ASSETS / 'actual_display.jpg'))

print(f"Expected planogram shape: {exp_img.shape if exp_img is not None else 'None'}")
print(f"Actual display shape: {act_img.shape if act_img is not None else 'None'}")

print(f"Total SKU metadata records: {len(sku_meta)}")
print(f"Layout total expected facings: {layout.get('total_expected_facings')}")
print(f"Layout expected_slots count: {len(layout.get('expected_slots', []))}")

# Print unique families and brands in sku_metadata
articles = {}
for s in sku_meta:
    art = str(s.get('ArticleID'))
    articles[art] = s

print(f"Unique ArticleIDs in metadata: {len(articles)}")

# Print slots shelf breakdown
shelves = {}
for slot in layout.get('expected_slots', []):
    sh = slot['shelf']
    shelves[sh] = shelves.get(sh, 0) + 1

print("Shelves count breakdown in layout.json:")
for sh in sorted(shelves.keys()):
    print(f"  Shelf {sh}: {shelves[sh]} facings")

print("\nSample SKU catalog items:")
for i, s in enumerate(sku_meta[:10]):
    print(f"  ArticleID: {s.get('ArticleID')}, Name: {s.get('ItemName')}, Upc: {s.get('UpcCode')}, Active: {s.get('Active')}")
