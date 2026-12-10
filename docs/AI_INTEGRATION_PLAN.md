# Full-display compliance with Firebase AI Logic

The Android app sends two separate image requests to Gemini 4 Hydrogen through the Firebase AI Logic Android SDK and Gemini Developer API. The approved-image request reads expected slots, SKU identities, and facings. The actual-image request uses the same SKU catalog and any selected reference photos. It gets approved slot geometry without approved SKU assignments. Both requests require Firebase App Check and explicit confirmation that the selected inputs are authorized for upload. Kotlin validates and compares the structured responses.

## Firebase setup

1. In an authorized Firebase project, register the Android app with the package name `com.planogram.compliance`. Download its `google-services.json`, place it at `app/google-services.json`, and rebuild. The file is ignored by Git. Use the Firebase Android configuration as downloaded. Keep the Gemini API key managed by Firebase.
2. Open **AI Services → AI Logic** in the Firebase console and complete the setup for the **Gemini Developer API**. Verify that the project can use `gemini-4-hydrogen`. Choose a Firebase project and service terms approved for the data you intend to send.
3. For a local debug build, install and run the app. Trigger analysis with authorized inputs to initialize the debug provider. In Logcat, locate the generated App Check debug secret. In **App Check → Apps**, open the app’s menu, select **Manage debug tokens**, and register that secret. Keep it private. Retry analysis after registration.
4. For release, register the Android app with the **Play Integrity** provider in Firebase App Check and add the SHA-256 fingerprint of the certificate that signs the distributed APK. Link the Play Integrity API to the same Google Cloud project in Google Play Console and configure the device verdicts for the intended distribution channel. Verify App Check enforcement for **Firebase AI Logic**.

[Firebase Android setup](https://firebase.google.com/docs/android/setup) · [AI Logic setup](https://firebase.google.com/docs/ai-logic/get-started) · [App Check for AI Logic](https://firebase.google.com/docs/ai-logic/app-check) · [Android debug provider](https://firebase.google.com/docs/app-check/android/debug-provider) · [Play Integrity provider](https://firebase.google.com/docs/app-check/android/play-integrity-provider)

## SKU metadata

Import a UTF-8 JSON file smaller than 256 KB with 1–250 products. SKU IDs are case-sensitive and unique. Add optional visual notes to distinguish similar packaging. Attach up to eight optional product reference photos, one per SKU, on the approved planogram screen. Choose only references authorized for Gemini processing.

```json
{
  "products": [
    {"sku": "OAT-1L", "name": "Oat drink 1 L", "visualNotes": "Blue stripe and 1 L below the logo"},
    {"sku": "OAT-500", "name": "Oat drink 500 mL", "visualNotes": "Blue stripe and 500 mL below the logo"}
  ]
}
```

## Live verification

Use labeled images of a complete display with at least two shelves, repeated SKUs, and a planned empty position. Before each run, record expected and actual SKU, shelf, position, visible facings, and visibility by hand. Compare the returned findings and overlays with those labels.

| Example | Manual check |
| --- | --- |
| Fully compliant | Each planned slot and facing count agrees, including the empty position. |
| Incorrect placement | A swapped pair produces two placement mismatches. |
| Missing product | A clearly visible empty slot is a mismatch. |
| Incorrect facings | A visible count difference on one shelf is flagged at that position. |
| Unreadable product | Glare, occlusion, or indistinguishable variants produce uncertainty. |
| Additional product | A visible product outside approved slots is flagged if its position and identity are verified. |
| Multiple shelves | Distinct findings appear for all shelves, and repeated SKUs are evaluated per position. |
| Rotated or cropped image | Overlays follow the upright preview. Uncovered or unalignable positions are uncertain. |

The app keeps images and results in memory for the current analysis. Demo validation uses structured fixtures in unit tests. Camera capture, Gemini SKU accuracy, and overlay accuracy on real shelf photographs should be assessed on the target device with the authorized examples above. There is no percentage score.
