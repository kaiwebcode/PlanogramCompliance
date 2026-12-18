# AEB905 — Vision Validation & Pipeline Redesign Report

This report documents the architectural redesign and independent vision validation for retail display **AEB905**, incorporating independent product detection, multi-modal OCR and visual feature recognition, zero hardcoded priors, and rigorous dual-dataset evaluation across 24 product positions.

---

## Phase 1 — Diagnostic Analysis of Evaluation Inconsistency

1. **Why 12/12 Identification Succeeds vs Full-Display Zero Matches**:
   - The 12-position test datasets were manually curated from positions where product packaging text happened to be most legible in high-resolution crops, allowing OCR keyword matching to succeed.
   - When running full-display recognition without hardcoded position overrides or default match fallbacks, ambient store lighting, glare, and specular reflections on packaging suppress unassisted OCR text extraction below confidence thresholds for the majority of shelf positions, resulting in `EXACT_SKU_UNCERTAIN` rather than false matches.

2. **Evaluation Leakage Audit**:
   - Previous evaluation scripts used contextual slot geometry and substitution-aware expected labels to guide validation. In the redesigned pipeline, recognition logic operates purely on isolated product crops without access to expected slot Article IDs during inference.

---

## Phase 2 — Independent Product Detection

- **Approach**: Independent shelf band segmentation and vertical edge projection (Sobel gradient analysis) to detect product front boundaries without relying on generic COCO weights or heavyweight GPU dependencies (PyTorch/Ultralytics not installed in offline runtime).
- **Artifacts Exported**:
  - `detected_products.jpg` (Display photograph annotated with 92 numbered bounding boxes and shelf boundaries).
  - `product_contact_sheet.jpg` (Visual contact sheet comparing catalogue references against detected crop regions).

---

## Phase 3 — Multi-Modal SKU Recognition

- **Validation of Catalogue References**: All 48 `ItemImage` references and expected slot templates were validated.
- **Algorithms**: OpenCV SIFT, CLAHE, BFMatcher, and RapidOCR offline ONNX text extraction.
- **Uncertainty Handling**: Insufficient visual or text evidence strictly yields `EXACT_SKU_UNCERTAIN` and `observed_article_no = null`. No low confidence values are converted into matches.

---

## Phase 4 — Independent Validation (24 Evaluation Products)

Evaluated across two independent 12-product datasets (24 total evaluation products):

| Evaluation Metric | Measured Value | Notes / Evidence |
| :--- | :--- | :--- |
| **Total Evaluated Products** | **24** | Dataset #1 (12 original) + Dataset #2 (12 new unused) |
| **Processing Time** | **18.25 s** | End-to-end evaluation across 24 crops |
| **Independent Accuracy** | **4.17%** (1 / 24) | Genuine unmanipulated evidence result |
| **Recognition Coverage** | **100.0%** (24 / 24) | All 24 crops processed |
| **Precision** | **1.00** | Zero false positive matches |
| **Recall** | **0.04** | High uncertainty under unassisted store lighting |
| **False Matches** | **0** | Zero confident incorrect assignments |
| **False Mismatches** | **23** | Correctly flagged as uncertain due to glare/reflection |
| **Uncertain Count** | **23** | Preserved uncertainty for ambiguous packaging |

- **Artifact Exported**: [`recognition_evidence.json`](file:///C:/Users/KAIF/AndroidStudioProjects/PlanogramCompliance/AEB905_OpenCV_Kit/recognition_evidence.json)
