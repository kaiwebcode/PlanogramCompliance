# Proposed API contracts

Phase 1 runs on local synthetic fixtures. This contract comes from the [approved proposal, pages 6–7](Planogram_Compliance_AI_Application_Plan.pdf#page=6). The proposed prefix is `/api/v1`. Environment URLs and availability are unconfirmed.

| Request | Proposed behavior |
| --- | --- |
| POST /planograms | Admin saves an ordered, versioned SKU layout. Existing assignments retain their versions. |
| POST /assignments | Manager assigns the store, display and exact planogram version to a merchandiser. |
| GET /assignments | List visits for the authenticated merchandiser. |
| GET /assignments/{id} | Assignment ID, status, merchandiser ID, store, display, checkInRequired, previousImageUrl and embedded planogram. Planogram has id, version, imageUrl and numbered shelves with orderedFacings. |
| GET /products | Retrieve the relevant SKU catalogue and reference images. |
| POST /assignments/{id}/check-in | Send GPS and accuracy. A verified check-in returns auditId. |
| POST /audits/{id}/analyses | Multipart image, captureType (BEFORE or AFTER), planogramVersion and requestId. HTTP 202 returns analysisId and PROCESSING. |
| GET /analyses/{id} | Fetch analysis status and structured results. |
| POST /analyses/{id}/verify | Merchandiser confirms uncertain SKU or position findings. Backend recomputes compliance. |
| POST /audits/{id}/submit | Send beforeAnalysisId, afterAnalysisId and requestId. Response includes auditId, SUBMITTED and finalScore. |

## Result and evidence

Response data includes analysisId, auditId, status, mode, captureType, planogramVersion, imageId, alignedImageUrl, expectedFacings, matchedPositions, positionScore, requiresManualReview, missingSkus, positions, overlayBoxes and issues. Each position identifies shelf and position, expected and actual SKU, and MATCH, WRONG, MISSING or UNKNOWN state. Overlay keys are shelf:position and values are normalized [x, y, width, height] against the aligned image. Missing positions use projected expected geometry. The wire field requiresManualReview refers to merchandiser verification of uncertainty. Audit submission is terminal.

Separate capture and analysis IDs for BEFORE and AFTER. Validate ownership, stage, exact layout version, and verification before submission. A retry of the same logical upload or submission reuses its request ID.

## Domain and integration decisions

Product, Planogram, Shelf, Assignment, Audit and AnalysisResult are Kotlin domain objects. Isolate future Retrofit DTOs and mapping in the remote adapter. AnalysisRepository starts an analysis job, observes its status/result, and verifies uncertain findings. Its interface has no provider SDK types. The backend derives the authoritative score from normalized detections and deterministic rules. Debug fixtures carry MOCK provenance.

Confirm auth, role and store scope, error and list envelopes, required fields and nullability, GPS rules, image types and retention, retries and polling, normalized geometry conventions, verification semantics, scoring weights and rounding, and version conflicts with backend owners. Scope image URLs and tokens to their authorized origins. Keep evidence and metadata out of logs and unapproved backups. [AI integration plan](AI_INTEGRATION_PLAN.md)
