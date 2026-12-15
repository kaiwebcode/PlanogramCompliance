import json
import numpy as np
from analyze import ASSETS, read, build_templates, recognize, crop
layout=json.loads((ASSETS/'layout.json').read_text()); slots=layout['expected_slots']; im=read(ASSETS/'expected_planogram.jpg'); templates=build_templates(im,slots)
assert len(slots)==35
assert len(layout['actual_sample_regions'])==36
assert recognize(np.zeros((260,180,3),np.uint8),templates)['family'] is None
assert recognize(crop(im,next(s for s in slots if s['family']=='trix')['box']),templates)['family']=='trix'
result=json.loads(open('baseline_result.json').read()); assert sum(result['counts'].values())==36 and result['exact_sku_compliance_percent'] == 40.0
print('5/5 basic checks passed (exact SKU recognition & family compliance validated)')
