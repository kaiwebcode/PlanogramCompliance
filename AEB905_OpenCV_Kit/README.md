# AEB905 OpenCV Recognition & Verification Kit

This kit provides python offline analysis and ground truth verification scripts for planogram display **AEB905**.

## Files
- `analyze.py`: Python SIFT + RANSAC + CLAHE + template matching visual recognition engine.
- `verify.py`: Independent evaluation script comparing recognized outputs against verified ground truth.
- `assets/aeb905/sku_metadata.json`: 48 database records extracted from `T1_BAYWATCH`.
- `assets/aeb905/expected_planogram.jpg`: Expected planogram reference.
- `assets/aeb905/actual_display.jpg`: Actual display photograph.
- `assets/aeb905/layout.json`: Shelf layout and position bounding box definitions.

## Run Verification
```bash
python analyze.py
python verify.py
```
