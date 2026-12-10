# PG001 offline OpenCV proof of concept

## What is included
- `assets/pg001/expected_planogram.jpeg`: supplied yoo1.jpeg (the third uploaded image is byte-identical).
- `assets/pg001/actual_display.jpeg`: supplied yoo2.jpeg.
- `assets/pg001/PG001.json`: original metadata, unmodified. The localhost URLs are metadata only, not runtime dependencies.
- `assets/pg001/templates/`: six lossless normalized reference crops from the approved image only.
- `assets/pg001/geometry.json`: manually annotated planned product regions and shelf-frame anchors from the approved image. Two shelves, 8 + 6 planned facings.
- `analyze.py`: tested Python/OpenCV reference algorithm. `sample_result.json`: actual run output. `verify.py`: eight regression checks. `verification_results.json`: observed test results.
- `android/Pg001TemplateAnalyzer.kt`: Kotlin/OpenCV port for host Android app. NOT compiled or tested in Android here; agent must adapt and verify it.

## Laptop reproduction (PowerShell)
```powershell
python -m pip install opencv-python numpy
python analyze.py --out sample_result.json
python verify.py
# use a different already aligned actual image
python analyze.py --actual "C:\path\to\photo.jpg"
```
`--corners x1 y1 x2 y2 x3 y3 x4 y4` optionally rectifies an actual photo using four corresponding complete-canvas corners TL TR BR BL. The fixed geometry needs matching camera framing. Not a general product detector.

## Android integration
Copy `assets/pg001` to `app/src/main/assets/pg001`. Copy the Kotlin class into an appropriate source package, e.g. `app/src/main/java/com/planogram/compliance/cv/`. Add a pinned compatible official `org.opencv:opencv` Android Maven dependency (4.9.0 or a verified newer compatible version). Initialize OpenCV; run `Pg001TemplateAnalyzer(context).analyze(actualBitmap)` in `Dispatchers.Default` and map the returned JSON into the app's UI state. Honor `INSUFFICIENT_EVIDENCE`, no score. The actual bitmap must be EXIF-corrected and correspond to the same display. Add optional manual four-corner rectification if camera framing differs. Preserve camera/photo picker, restore sample and clean image previews. Reset result state on input changes, stop spinner on failure. Use original PG001 field names and sum facings; do not load localhost URLs. No ML Kit fallback, hardcoded results or image overlays. Use `sample_result.json` as a regression oracle only, NEVER as live output. Use `verify.py` for reference behavior; port pixel-change cases to Android instrumentation tests and verify native OpenCV on device. Test camera and gallery separately. 

## Scope and limits
This is classical computer vision, not a trained AI model. Correlation scores are similarity measures, not probabilities. Thresholds are calibrated to the supplied aligned, rendered sample; no independent real-world dataset. Recognition independently compares all six templates per planned slot. The empty classifier requires low texture AND wood-like color, but is not robust to arbitrary scenes or solid-color objects. The frame anchor gate is a simple safeguard, not a general display identifier. Photos with unknown scale, angle, glare, occlusion, or crop may require rectification or yield uncertainty. Only planned visible facings are evaluated; extras outside planned slots, stock quantities, barcode, prices and promo tags are not verified. 14/14 sample verdict agreement is not a general accuracy guarantee. The original images are not altered.
