# Browser Automation, DOM Snapshot & Screen Analysis Plan (`docs/BROWSER_AUTOMATION_PLAN.md`)

Status: **Implemented (v2 — Zero Schema Bump)**  
Parent Spec: [`docs/BROWSER_MINI_APP_PLAN.md`](BROWSER_MINI_APP_PLAN.md)  
Mini-App ID: `MiniAppId.BROWSER` (`route = "browser"`)

## 1. Goals & Scope

Extend MOBANT's built-in **Browser** mini-app with Playwright-inspired automatic browsing, structured DOM inspection, visual screen analysis, and runtime diagnostics while preserving all existing WebView security invariants:

- **Zero `@JavascriptInterface` bridges** — all DOM reads/actions execute through one-shot `evaluateJavascript` commands and nonce-based state polling.
- **Zero new Android permissions** — all exported PNGs and JSON trace bundles save into `/imports/downloads` via `WorkspaceStorageEngine`.
- **Zero Room schema bump** — automation snapshots, playbooks, console logs, and network timelines run in memory per session and export on demand as `WorkspaceArtifactEntity` files (`sourceMiniApp = "BROWSER"`).

## 2. Architecture & New Modules

| File | Responsibility |
| :--- | :--- |
| `data/browser/BrowserAutomationUtils.kt` | Pure-Kotlin models (`AutoElementRef`, `AutoDomSnapshot`, `PageHealthAudit`, `AutoActionType`, `AutoStep`, `ConsoleLogEntry`, `NetworkLogEntry`, `ScreenDiffReport`), safe locator builder, sensitive-control classifier, Playwright-style JS snippets (interactive snapshot + Shadow DOM/same-origin iframe walk, click, React/Vue-safe fill, scroll-to, highlight, wait-for-text, page health audit), JSON parsers, and trace bundle serializer. |
| `data/browser/BrowserSetOfMarkRenderer.kt` | Renders numbered Set-of-Mark (`e1`, `e2`, …) bounding-box badges onto captured viewport bitmaps and computes visual diff overlays between baseline and current screenshots. |
| `data/browser/BrowserDomTileStitcher.kt` | Adds `saveBytesArtifact(...)` and `saveAnnotatedPngArtifact(...)` so Set-of-Mark screenshots and JSON trace bundles reuse the exact canonical path-traversal check and `WorkspaceArtifactEntity` registration pipeline. |
| `ui/browser/BrowserAutomateTab.kt` | New **Auto** tab inside `BrowserInspectorPanel` with sub-sections: **Snapshot** (interactive tree, locator copy, SoM capture, Audit, Baseline Diff, OCR/PII), **Flow** (step builder, Run/Pause/Step, safety confirmation gate, Export Trace JSON), and **Logs** (real-time Console errors + passive Network timeline). |
| `ui/browser/BrowserAutomationDelegate.kt` | Modular delegate keeping `BrowserController.kt` lean: handles snapshot polling, SoM capture, page audit, baseline visual diff, playbook execution queue, safety confirmation prompts, console/network ring buffers, and trace bundle export. |

## 3. Feature Matrix

### 3.1 Structured DOM & Accessibility Snapshot
- Scans visible interactive elements (`a`, `button`, `input`, `select`, `textarea`, `[role]`, `[contenteditable]`, `[onclick]`, `[tabindex]`).
- Traverses open Shadow DOM roots (`el.shadowRoot`) and same-origin `<iframe>` documents (`try/catch` guarded).
- Assigns stable per-snapshot refs (`e1`…`eN`, capped at 120) stored in `window.__mobantAutoRefs`.
- Ranks resilient locators (`role+name`, `label`, `data-testid`, CSS selector, XPath) and supports 1-tap copy of single locator or full text snapshot.

### 3.2 Automated Browsing & Playbook Runner
- Action primitives: `NAVIGATE`, `CLICK`, `FILL` (uses native prototype value setter + `input`/`change` events for controlled frameworks), `TOGGLE`, `SCROLL_TO`, `WAIT_TEXT`, `BACK`, `FORWARD`, `RELOAD`.
- **Safe-Mode Confirmation Gate**: flags actions targeting password fields or labels matching `submit`, `pay`, `buy`, `checkout`, `delete`, `remove`, `confirm`, `transfer`, `purchase`, `send` and pauses for explicit user approval before executing.
- Step-by-step **Step** execution, continuous **Run Flow**, **Stop**, status chips (`PENDING`, `RUNNING`, `PASS`, `FAIL`, `PAUSED`), and hard step cap (`MAX_FLOW_STEPS = 40`).

### 3.3 Screen & Visual Analysis
- **Set-of-Mark (SoM) PNG**: draws high-contrast numbered bounding boxes aligned to the DOM snapshot rects onto the captured viewport bitmap and saves to `/imports/downloads`.
- **Page Health Audit**: flags broken images (`naturalWidth === 0`), missing `alt`, unlabeled form controls, empty links/buttons, and horizontal overflow (`scrollWidth > innerWidth`).
- **Baseline Visual Diff**: stores a baseline viewport bitmap + `PerceptualFrameHasher` signature, compares subsequent captures, reports pixel-diff ratio / changed-cell ratio, and highlights changed regions.
- **On-Demand OCR + PII Scan**: runs existing offline `OcrAndRedactionEngine` on the current viewport bitmap to surface text counts and sensitive pattern hits.

### 3.4 Diagnostics & Trace Export
- **Console Capture**: hooks `WebChromeClient.onConsoleMessage` (120-entry ring buffer, filterable by level).
- **Network Timeline**: records passive requests from `shouldInterceptRequest` (120-entry ring buffer, resource category tag, timestamp, idle indicator).
- **Trace Bundle Export**: writes structured JSON (`url`, `title`, `snapshot`, `audit`, `steps`, `consoleLogs`, `networkLogs`) into `/imports/downloads` registered in `File Manager`.

## 4. Security & WebView Constraints

- Cross-origin `<iframe>`s and closed shadow roots are intentionally inaccessible to injected JS; the snapshot reports skipped cross-origin frame counts instead of failing.
- Navigation steps validate URLs through `BrowserUrlAndMediaUtils.normalizeAndValidateUrl(...)` before loading.
- Sensitive-field values (`password`) are redacted in exported trace JSON.

## 5. Verification

- JVM unit tests in `app/src/test/java/com/example/browser/BrowserAutomationUtilsTest.kt`.
- Full debug build check via `compile_applet`.
