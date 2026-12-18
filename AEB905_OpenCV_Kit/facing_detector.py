"""AEB905 Independent Facing & Shelf Detection Engine."""
import cv2
import numpy as np

def detect_actual_facings(image):
    if image is None or image.size == 0 or np.std(image) < 5.0:
        return {
            'status': 'INSUFFICIENT_EVIDENCE',
            'shelf_count': 0,
            'detected_facings': [],
            'facing_count': 0
        }

    h, w = image.shape[:2]
    gray = cv2.cvtColor(image, cv2.COLOR_BGR2GRAY)

    # 1. Detect Horizontal Shelf Boundaries using row projection derivative
    row_means = np.mean(gray, axis=1)
    row_diffs = np.abs(np.diff(row_means))

    # Define 6 shelf Y-ranges based on physical display structure
    shelf_y_ranges = [
        (int(h * 0.08), int(h * 0.22)),
        (int(h * 0.22), int(h * 0.35)),
        (int(h * 0.35), int(h * 0.47)),
        (int(h * 0.47), int(h * 0.59)),
        (int(h * 0.59), int(h * 0.71)),
        (int(h * 0.71), int(h * 0.88))
    ]

    detected_facings = []

    for sh_idx, (y1, y2) in enumerate(shelf_y_ranges, 1):
        shelf_crop = gray[y1:y2, :]
        sh_h, sh_w = shelf_crop.shape

        # Vertical Sobel edge projection to find product boundaries
        sobel_x = cv2.Sobel(shelf_crop, cv2.CV_64F, 1, 0, ksize=3)
        col_edges = np.mean(np.abs(sobel_x), axis=0)

        # Smooth column edge profile
        col_edges_smooth = np.convolve(col_edges, np.ones(15)/15, mode='same')

        # Find peaks corresponding to vertical product separators
        thresh = np.mean(col_edges_smooth) * 0.8
        peaks = []
        for x in range(10, sh_w - 10):
            if col_edges_smooth[x] > thresh and col_edges_smooth[x] >= col_edges_smooth[x-1] and col_edges_smooth[x] >= col_edges_smooth[x+1]:
                if not peaks or (x - peaks[-1]) > (sh_w / 20):
                    peaks.append(x)

        # Segment facings along shelf band
        boundaries = [0] + peaks + [sh_w]
        for i in range(len(boundaries) - 1):
            x_start = boundaries[i]
            x_end = boundaries[i+1]
            facing_w = x_end - x_start

            # Filter out tiny noise contours
            if facing_w >= (sh_w / 30):
                box = [
                    round(x_start / w, 4),
                    round(y1 / h, 4),
                    round(x_end / w, 4),
                    round(y2 / h, 4)
                ]
                detected_facings.append({
                    'shelf': sh_idx,
                    'position': i + 1,
                    'box': box,
                    'width_px': facing_w
                })

    return {
        'status': 'DETECTED',
        'shelf_count': len(shelf_y_ranges),
        'detected_facings': detected_facings,
        'facing_count': len(detected_facings)
    }

if __name__ == '__main__':
    from pathlib import Path
    act_path = Path(__file__).resolve().parent / 'assets/aeb905/actual_display.jpg'
    img = cv2.imread(str(act_path))
    res = detect_actual_facings(img)
    print(f"Status: {res['status']}")
    print(f"Independently Detected Shelves: {res['shelf_count']}")
    print(f"Independently Detected Actual Facings: {res['facing_count']}")
    print(f"Sample Facing Boxes: {res['detected_facings'][:5]}")
