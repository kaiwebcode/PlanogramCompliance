# Phase 1 implementation plan

**AI-Powered Planogram Compliance · Draft for review · 8 December 2026**

This phase establishes the Android app structure and a working demonstration of the approved workflow with local fixtures. The product requires real AI to recognize shelf products and compare them against the assigned planogram. The foundation exercises the same screen sequence and data boundaries with simulated check-in, sample photos, and canned analysis results. The audit ends when the merchandiser submits it.

The approved proposal defines Foundation in broad terms, including GPS and camera flow. This plan interprets that as building those screen flows with fakes first, consistent with the request for a mock foundation. Confirm whether Phase 1 also needs a physical-device GPS or CameraX spike before committing to implementation. [Approved proposal, pages 1 and 8](Planogram_Compliance_AI_Application_Plan.pdf#page=8)

## 1. Project and SDK baseline

| Area | Current project | Phase 1 decision |
| --- | --- | --- |
| Module and package | Single `:app` module with namespace and application ID `com.planogram.compliance` | Keep one module and organize by feature. |
| Android SDK | `minSdk 24`, `compileSdk 37`, `targetSdk 37` | Keep these values. Check device fleet support at API 24 or later and smoke-test on API 24 and API 37. Keep compile/target SDK decisions distinct from future distribution requirements. |
| Build toolchain | AGP 9.5.3, Gradle wrapper 9.6.0, Gradle daemon criteria JDK 25, Java source/target 11 | Keep the checked-in wrapper and daemon criteria. Ensure CI can provision JDK 25 and the API 37 SDK. JDK 25 runs the build here. Java 11 is the app bytecode target. Check the effective Kotlin JVM target when adding dependencies. |
| Kotlin and Compose | AGP built-in Kotlin with Compose plugin 2.2.10. Compose BOM 2026.02.01, Activity Compose 1.13.0, Core KTX 1.19.1, Lifecycle Runtime KTX 2.11.0 | Start from the existing pins and keep Compose artifacts BOM-managed. Match any additional Kotlin compiler plugin to the effective Kotlin version. |
| App and tests | One edge-to-edge `MainActivity` showing the template greeting. The starter theme uses light/dark palettes and Android 12+ dynamic color. JUnit 4 and AndroidX/Compose test dependencies are present with one template local test and one template device test. | Replace the greeting with the app shell. Reuse the theme entry point and existing test runner. |
| Local verification | Android Studio successfully ran `:app:assembleDebug :app:testDebugUnitTest :app:lintDebug`. One starter unit test passed. The initial offline run lacked cached lint tooling and the dependency-enabled run resolved it. | Record a build and dependency report when the foundation lands. Device behavior and new dependency combinations are still pending. |

Project sources are [app Gradle configuration](../app/build.gradle.kts), [version catalog](../gradle/libs.versions.toml), [wrapper](../gradle/wrapper/gradle-wrapper.properties), and [daemon JVM criteria](../gradle/gradle-daemon-jvm.properties). AGP 9.5 supports API 37, has a Gradle 9.6.0 minimum, and lists JDK 17 as its minimum. [AGP 9.5 compatibility](https://developer.android.com/build/releases/agp-9-5-0-release-notes) · [Built-in Kotlin](https://developer.android.com/build/migrate-to-built-in-kotlin)

### Dependency plan

Pin aliases in `libs.versions.toml` when the consuming feature lands. The Phase 1 additions below are starting pins. The baseline run verified the existing catalog. It did not resolve the proposed additions.

| When | Library and version | Use and compatibility gate |
| --- | --- | --- |
| Keep | Compose BOM **2026.02.01** for Compose UI, Material 3, tooling and Compose tests | Keep Compose libraries on one resolved graph. Check whether Lifecycle or Navigation selects newer Compose artifacts and align the BOM if the graph requires it. |
| Phase 1 | `androidx.lifecycle:lifecycle-runtime-compose`, `lifecycle-viewmodel-compose`, and `lifecycle-viewmodel-ktx` **2.11.0** | Match the existing Lifecycle line. Use lifecycle-aware state collection and screen-scoped ViewModels. [Lifecycle release notes](https://developer.android.com/jetpack/androidx/releases/lifecycle) |
| Phase 1 | `androidx.navigation:navigation-compose` **2.10.2** and `navigation-testing` at the same version for navigation tests | Navigation 2.10 supports API 24. Start with centralized route definitions and ID arguments. [Navigation release notes](https://developer.android.com/jetpack/androidx/releases/navigation) |
| Phase 1 | `kotlinx-coroutines-android` and `kotlinx-coroutines-test` **1.10.2** starting pin | Check the versions already selected transitively. Keep Android, core, and test aligned on the compatible resolved version. Use JUnit **4.13.2**, AndroidX JUnit **1.3.0**, and Espresso **3.7.0** from the existing catalog. [Coroutines 1.10.2](https://github.com/Kotlin/kotlinx.coroutines/releases/tag/1.10.2) |
| Phase 1 | `io.coil-kt.coil3:coil-compose` **3.3.0** | Render bundled sample photos. This line was built with Kotlin 2.2.0 and its Compose artifact uses Java 11 bytecode. Select a supported network integration once authenticated image delivery is defined. [Coil releases](https://coil-kt.github.io/coil/changelog/#330-july-22-2025) |
| API integration | `com.squareup.retrofit2:retrofit` **3.0.0**, with its OkHttp **4.12.0** baseline for compatibility evaluation | Pick a supported OkHttp release and a JSON converter when integrating, with a dependency security review and MockWebServer contract tests. Confirm the pair before shipping. [Retrofit changelog](https://github.com/square/retrofit/blob/trunk/CHANGELOG.md) |
| Device capture | CameraX `camera-camera2`, `camera-lifecycle`, `camera-view` **1.7.0** candidate | Verify manifest merging and real-device preview, capture and rotation when enabling the adapter. [CameraX releases](https://developer.android.com/jetpack/androidx/releases/camera) |
| Local drafts | Room `room-runtime` and `room-compiler` **2.8.5**, KSP **2.3.4** candidate | Room 2.8 supports API 23+. Verify KSP2 against resolved Kotlin and AGP before adding schemas and migrations. [Room releases](https://developer.android.com/jetpack/androidx/releases/room) · [KSP compatibility](https://developer.android.com/build/migrate-to-ksp) |
| Durable upload retries | `androidx.work:work-runtime-ktx` **2.12.0** candidate | WorkManager 2.12 requires API 24. Add when persistent upload retry behavior is implemented. [WorkManager releases](https://developer.android.com/jetpack/androidx/releases/work) |

During implementation, inspect the debug and release dependency graphs for Kotlin metadata, Compose conflicts, AAR SDK requirements, and dependency-driven minSdk changes. Add libraries in small groups and rerun assembly, tests, and lint. Use Lint API checks and verify the API 24 runtime. Use epoch timestamps or confirm core library desugaring before using Java time APIs unavailable on API 24. Keep the current toolchain until a verified incompatibility requires an explicit change.

## 2. Architecture and package structure

| Package under `com.planogram.compliance` | Responsibility |
| --- | --- |
| Root and `app` | Thin activity, app composition root, ViewModel factories, and mock session wiring. |
| `navigation` | Root NavHost, role graphs, route arguments, and session-based access checks. |
| `ui.theme`, `ui.components` | Material 3 scheme and tokens, app scaffold, cards, status labels, and state surfaces. |
| `feature.admin.planogram` | Dashboard and sample planogram editor. |
| `feature.manager.assignment` | Dashboard, assignment form, and local assignment confirmation. |
| `feature.merchandiser.assignment`, `feature.merchandiser.audit` | Assigned visits and display reference. Guided check-in, sample capture, result, correction, and submission preview. |
| `domain.model`, `domain.repository` | Pure Kotlin models, invariants, and repository interfaces. |
| `data.mock` in the debug/test boundary | Fixture data and in-memory repository implementations. |
| Future `data.remote`, `data.local` and platform adapters | API DTOs and mapping, Room entities and DAOs, and device capture/location adapters when used. |

A screen emits UI actions to its ViewModel. The ViewModel validates input, calls repositories, and exposes immutable `StateFlow<UiState>`. A route composable collects with `collectAsStateWithLifecycle` and passes state and callbacks into a render-only screen. Keep workflow transitions in testable Kotlin where more than one screen uses them. Scope the audit draft to its navigation graph, store only IDs and small UI input in saved state, and key result/submission state by audit and capture stage. If Android restores a route after the in-memory demo data is gone, route safely back to the dashboard with a message.

Use a small app container and constructor injection to supply fakes and ViewModels. Keep Android, network, Room, and image-loader types out of the domain. Share a single in-memory fixture store for the connected demo. Clear role-scoped navigation and ViewModel state on a debug identity change while keeping synthetic cross-role records available for the demo sequence. Restrict the mock session and data to debug/test and verify that release wiring cannot load them. The release build can display a neutral unavailable state until authenticated wiring exists.

## 3. Material 3 and screen states

Build on `PlanogramComplianceTheme` with light/dark schemes, Material 3 typography and shapes, and shared spacing tokens. Use a predictable light/dark palette for the demo design review and allow a separate decision on Android 12+ dynamic color after brand review. Use one scaffold with consistent title, back behavior and insets, and adapt dense content to scroll on compact screens and large fonts. Give the primary action a stable placement with a 48 dp minimum touch target. Keep strings in resources and use TalkBack-friendly semantics.

Use reusable list cards, section headings, form fields, and status labels. Mark match, wrong placement, missing facing, and uncertain positions using text and shape as well as color. Show uncertainty with an explicit verification action. Use a persistent **Demo data** label and **Mock analysis · sample result** on analysis and completion views. Bundle any sample images and label before and after independently. An accessible issue list should communicate the same findings as the overlay.

| State | UI behavior |
| --- | --- |
| Loading | Show progress with an accessible label. Preserve entered form data. Analysis processing displays the capture stage and disables repeated submission while in progress. |
| Content | Render role-scoped rows, details, or results. Enable actions when prerequisites pass. If refreshing existing content, retain it and show inline progress. |
| Empty | Explain the role-specific reason, such as no assigned visits. Offer only an in-scope next action. Zero discrepancies is a successful result with a score and evidence. |
| Error | Show a readable cause and a recoverable action such as retry, retake, or reselecting a fixture. Keep the last valid inputs. Display inline field errors for invalid forms and suppress raw exception details. |

## 4. Role navigation and initial dashboards

Start from the current session role. A debug-only role picker supplies separate synthetic identities. Enter one role graph at a time. Guard destination entry using role and object ownership, pass IDs rather than entire records, and reset the back stack when changing the demo identity. Real authorization will belong to the backend.

| Role | Dashboard and Phase 1 destinations |
| --- | --- |
| Admin | Planogram list and **Create planogram**. Sample editor selects catalogue SKUs, orders shelves and expected facings, validates locally, and saves a new immutable mock version. |
| Manager | **New assignment** and a confirmation state. Choose a sample store, display, exact saved planogram version and merchandiser. Confirm the assignment in local memory. The proposed assignment list API is merchandiser-scoped. |
| Merchandiser | **My assignments** and assigned-display reference. Continue through simulated GPS check-in → sample before photo → mock analysis and issue list → physical correction instruction → sample after photo → separate mock re-analysis → final submission preview. A simulated submission records a local terminal state. |

Use the PDF example as a linked end-to-end scenario. Before has four of six matching positions with Mint missing, Candy in Mint’s position, and one missing Candy facing on shelf 2. After has six of six matching positions and its own analysis ID. Gate the preview submission on verified check-in, both evidence stages, and verified analyses bound to the same audit and planogram version. A failed or uncertain fixture exercises the merchandiser’s retake or confirmation path. [Proposal, pages 2–5](Planogram_Compliance_AI_Application_Plan.pdf#page=2) · [Domain and API companion](Phase_1_Domain_and_API_Contract.md)

## 5. Implementation order and verification

1. Reproduce the baseline, resolve Phase 1 dependency pins and establish debug/test composition wiring.
2. Define the domain models, repository interfaces, fixture data, and role/access rules. Add tests for pure models, repository behavior, and transitions.
3. Establish theme tokens, reusable UI states, and role graphs. Implement the three dashboards and local Admin and Manager forms.
4. Wire the Merchandiser preview and its error paths. Validate fixture provenance, stage isolation, and final submission gating.
5. Run the build checks, smoke-test on both SDK boundaries, and review the approved contract gaps before starting live integration.

### Test plan

- **Local JVM tests.** Use JUnit 4 with deterministic in-memory fakes and coroutine test dispatchers. Verify planogram ordering with repeated SKUs, version immutability, assignment role/ownership, check-in gating, loading/content/empty/error with retry, before/after identity, unresolved uncertainty, stale or mismatched results, duplicate submit, and mock result provenance. Verify the PDF worked example as a fixture contract. Avoid deriving production scoring rules from the sample.
- **Compose and navigation smoke tests.** Use the existing device runner and Compose JUnit4 support in `src/androidTest`. Exercise each role’s start route, back behavior, cross-role denial, role changes, the linked fixture workflow, and screen state on rotation/restoration. Match accessibility semantics first. Check light/dark themes, large text, system bars, and API 24/37 on emulator or device.
- **Build gate.** Run `gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug`, `gradlew.bat :app:connectedDebugAndroidTest` on available API 24 and 37 targets, and `gradlew.bat :app:assembleRelease`. Verify that the release runtime excludes the fixture provider and role picker. Capture task outcomes, device SDKs and any unresolved warnings. Room migration, WorkManager retry and Retrofit contract tests begin when those adapters land.

## 6. Acceptance criteria

- [ ] The single-module app builds and passes local tests and lint with resolved dependency versions recorded. The device smoke checks pass on API 24 and API 37.
- [ ] The debug app opens the correct dashboard for each role. Cross-role routes and cross-merchandiser assignments are rejected and role changes clear protected navigation history.
- [ ] Admin can save a synthetic versioned layout with repeated SKU facings. Manager can assign an exact version to a store, display and merchandiser. The assigned merchandiser sees that exact immutable layout.
- [ ] The merchandiser can walk the sample before/after flow through local submission, with explicit demo labels from simulated check-in through the final screen. Missing evidence or unresolved uncertainty blocks submission.
- [ ] Shared loading, content, empty and error states are demonstrable and accessible. The score and its issue list agree with the selected fixture. The final audit is terminal and there is no manager-review destination.
- [ ] App screens rely on injected repository interfaces. The mock runtime works without credentials, network access, hardware permissions or live services. Release artifacts exclude mock wiring.
- [ ] Domain and proposed contract mappings, including unanswered backend and policy decisions, are documented in the companion plan.

## 7. Review decisions and integration dependencies

| Decision | Timing and proposed owner |
| --- | --- |
| Confirm Phase 1 mock-only GPS and capture or explicitly bring forward a hardware spike. Confirm supported device fleet and JDK 25/API 37 on CI. | Before implementation scheduling · Product / Android |
| Confirm approved role permissions, authentication method, session expiry, environment URLs, test accounts, and which retailer services can supply store, display, catalogue and assignment data. | Before live integration · Backend / Identity / Product |
| Confirm GPS tolerance and freshness, location-denied or approximate-location handling, scoring precision and pass criteria, verification rules, and final submission validation. | Before production behavior is committed · Retail operations / Product / Backend |
| Supply a pilot store/display, structured approved layout, 10–20 SKUs, catalogue reference images and labeled shelf photos. Approve cloud AI, privacy, retention, budget and pilot accuracy targets. | Before AI proof of concept · Retail operations / AI / Privacy |

The local foundation can proceed after plan approval using synthetic fixtures. Real AI proof of concept and production audit acceptance depend on the listed inputs. [Proposal build and approval, page 8](Planogram_Compliance_AI_Application_Plan.pdf#page=8)
