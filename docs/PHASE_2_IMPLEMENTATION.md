# Phase 2 Android implementation

The Android app preserves the approved seven-step workflow. Admin saves versioned layouts. Manager assigns and tracks visits. Merchandiser checks in, captures before evidence, reviews the comparison and corrects the shelf, captures after evidence, re-analyzes and submits. See the [approved proposal](Planogram_Compliance_AI_Application_Plan.pdf) and [proposed API contracts](API_CONTRACTS.md).

## Data integrity and UI

Creation forms retain a request ID in saved form state and close after a successful write. The debug repository scopes request keys by actor, checks that repeated keys carry the same payload, and returns the original record. Audit submission keeps the same request key for the same audit and pair of analysis IDs. Idempotency is in-memory for the debug session. The future service must enforce it across clients and process restarts.

The debug active-assignment policy defaults to reusing the existing matching visit. The matching key is store, display, merchandiser, and exact planogram version. After submission, a new request may create a new visit. The policy can be switched to allow a separate visit. Manager tracking includes Assigned, In progress and Submitted and contains no audit review. Admin version history groups by original ID. The visual editor retains ordered facings and accepts SKU catalogue selection, reorder, and add/remove operations. Similar layout or name warnings preserve legitimate saves.

The comparison uses existing AnalysisResult positions, accessible labels, and normalized-image geometry. Green indicates correct, red incorrect, dashed red projected missing, and amber uncertain. The sample scores remain 66.7% before and 100% after. Sample illustrations have mapped boxes for the worked example. Other layouts can use the shelf diagram. These are synthetic results. The future backend must establish image alignment and provide geometry and deterministic scores.

## Debug hardware feasibility

From the Merchandiser dashboard, open Camera and GPS feasibility. CameraX stores separate before and after photos in the app-private cache. The lab supports preview, retake, and deletion on exit with age-based cleanup for interrupted sessions. Photos and location fixes stay local. The lab has no analysis or upload action and is absent from release builds.

The one-shot foreground GPS test uses an on-device reference point the tester sets. Development limits are 100 m radius, 50 m maximum reported uncertainty, 30 s maximum location age, and 30 s timeout. Test approximate and denied permissions, disabled GPS, no fix, and capture/rotation behavior on a real phone. Actual store verification still needs confirmed store coordinates, retailer rules and backend authorization. Real recognition and Gemini integration remain pending. [AI integration plan](AI_INTEGRATION_PLAN.md)
