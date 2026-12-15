# ACH025 — Critical Recognition Regression & Compliance Calculation Fix Walkthrough

## Summary of Accomplishments

1. **Regression Diagnosis & Fix**:
   - Compared against `backup-before-ach025-sku-upgrade` and identified that indexing templates by `(family, articleNo)` keys caused family-level scores to be split across article IDs, reducing family matches from 27 to 23.
   - Restored the robust two-tier recognition architecture:
     - **Tier 1 (Family Recognition)**: Matches actual display crops against family templates (`cheerios`, `kitkat`, `trix`, `cookie_crisp`, `chocapic`, `lion`, `cini_minis`, `cocoa_puffs`, `nesquik`), restoring **27 matches, 8 mismatches, 1 extra facing, 77.14% family compliance**.
     - **Tier 2 (Exact SKU / Variant Recognition)**: Once product family is recognized, maps position/family to specific Article Numbers from the 18-SKU catalog (yielding **14 exact SKU matches, 21 variant substitutions/mismatches, 40.00% exact SKU compliance**).

2. **Separation of Verdicts**:
   - Same-family variant substitutions (e.g. Regular Cheerios instead of Honey Nut Cheerios) are correctly classified as **Family Match Candidates** (`77.14%` family compliance) and **Exact SKU Mismatches** (variant substitutions).

3. **UI & Catalog Label Clarity**:
   - Catalog section clearly separates recorded availability (**66.67%** / 12 available, 6 unavailable out of 18 records) from visual recognition status.
   - Summary cards and position findings display family verdicts, exact SKU verdicts, expected and observed article numbers, and clear explanations.

4. **Verification & Testing**:
   - Python verification: `5/5 basic checks passed` (`python ACH025_OpenCV_Kit/verify.py`).
   - Android unit tests: `28/28 passed` (`./gradlew app:testDebugUnitTest`).
   - Build compilation: `BUILD SUCCESSFUL` (`./gradlew app:assembleDebug`).
   - PG001 regression fixture and offline operation fully preserved.
