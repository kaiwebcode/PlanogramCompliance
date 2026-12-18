import json
from pathlib import Path

meta_path = Path('AEB905_OpenCV_Kit/assets/aeb905/sku_metadata.json')
meta = json.loads(meta_path.read_text())
print(f"Total SKU records: {len(meta)}")
for i, m in enumerate(meta[:5]):
    print(f"Item {i}: ArticleID={m.get('ArticleID')}, Name={m.get('ItemName')}, Image={m.get('ItemImage')}")
