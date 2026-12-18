import json
from pathlib import Path
import cv2
import numpy as np

BASE = Path(__file__).resolve().parent
ASSETS = BASE / 'assets/aeb905'

exp_img = cv2.imread(str(ASSETS / 'expected_planogram.jpg'))
act_img = cv2.imread(str(ASSETS / 'actual_display.jpg'))

h_e, w_e = exp_img.shape[:2]
h_a, w_a = act_img.shape[:2]

print(f"Expected planogram size: {w_e}x{h_e}")
print(f"Actual display size: {w_a}x{h_a}")

# Run CLAHE + SIFT
sift = cv2.SIFT_create(nfeatures=5000, contrastThreshold=0.01)
clahe = cv2.createCLAHE(clipLimit=2.0, tileGridSize=(8, 8))

gray_exp = cv2.cvtColor(exp_img, cv2.COLOR_BGR2GRAY)
gray_act = cv2.cvtColor(act_img, cv2.COLOR_BGR2GRAY)

g_exp_c = clahe.apply(gray_exp)
g_act_c = clahe.apply(gray_act)

kp_exp, des_exp = sift.detectAndCompute(g_exp_c, None)
kp_act, des_act = sift.detectAndCompute(g_act_c, None)

print(f"Keypoints - Expected: {len(kp_exp)}, Actual: {len(kp_act)}")

bf = cv2.BFMatcher()
matches = bf.knnMatch(des_exp, des_act, 2)

good = []
for m_pair in matches:
    if len(m_pair) == 2:
        m, n = m_pair
        if m.distance < 0.75 * n.distance:
            good.append(m)

print(f"Good matches: {len(good)}")

if len(good) >= 10:
    pts_exp = np.float32([kp_exp[m.queryIdx].pt for m in good]).reshape(-1, 1, 2)
    pts_act = np.float32([kp_act[m.trainIdx].pt for m in good]).reshape(-1, 1, 2)

    H, mask = cv2.findHomography(pts_act, pts_exp, cv2.RANSAC, 5.0)
    inliers = int(mask.sum()) if mask is not None else 0
    print(f"RANSAC Inliers: {inliers} / {len(good)}")

    if H is not None:
        # Warp actual_display to align with expected_planogram geometry
        act_registered = cv2.warpPerspective(act_img, H, (w_e, h_e))
        cv2.imwrite(str(BASE / 'act_registered_to_exp.jpg'), act_registered)
        print(f"Warped actual display saved to {BASE / 'act_registered_to_exp.jpg'}")
else:
    print("Not enough matches for homography")
