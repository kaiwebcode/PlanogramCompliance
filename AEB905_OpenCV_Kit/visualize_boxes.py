import json
from pathlib import Path
import cv2

BASE = Path(__file__).resolve().parent
ASSETS = BASE / 'assets/aeb905'

layout = json.loads((ASSETS / 'layout.json').read_text())
exp_img = cv2.imread(str(ASSETS / 'expected_planogram.jpg'))
act_img = cv2.imread(str(ASSETS / 'actual_display.jpg'))

exp_vis = exp_img.copy()
act_vis = act_img.copy()

h_e, w_e = exp_img.shape[:2]
h_a, w_a = act_img.shape[:2]

for slot in layout['expected_slots']:
    sh = slot['shelf']
    pos = slot['position']
    x1, y1, x2, y2 = slot['box']

    # Draw on expected
    ex1, ey1, ex2, ey2 = int(x1 * w_e), int(y1 * h_e), int(x2 * w_e), int(y2 * h_e)
    cv2.rectangle(exp_vis, (ex1, ey1), (ex2, ey2), (0, 255, 0), 2)
    cv2.putText(exp_vis, f"S{sh}P{pos}", (ex1+2, ey1+15), cv2.FONT_HERSHEY_SIMPLEX, 0.4, (0, 0, 255), 1)

    # Draw on actual
    ax1, ay1, ax2, ay2 = int(x1 * w_a), int(y1 * h_a), int(x2 * w_a), int(y2 * h_a)
    cv2.rectangle(act_vis, (ax1, ay1), (ax2, ay2), (0, 255, 0), 4)
    cv2.putText(act_vis, f"S{sh}P{pos}", (ax1+5, ay1+40), cv2.FONT_HERSHEY_SIMPLEX, 1.0, (0, 0, 255), 2)

cv2.imwrite(str(BASE / 'exp_annotated.jpg'), exp_vis)
cv2.imwrite(str(BASE / 'act_annotated.jpg'), act_vis)

print(f"Saved annotated images to {BASE / 'exp_annotated.jpg'} and {BASE / 'act_annotated.jpg'}")
