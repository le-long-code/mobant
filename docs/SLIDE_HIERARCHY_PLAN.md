# Slide Tree Hierarchy — Agile Implementation Plan (AI Studio Optimized)

This plan documents the approved **Implicit Outline Hierarchy** design for MOBANT's **Tutorials Mini-App (Slideshow Builder)**, structured as small, verifiable agile sprints optimized for **Google AI Studio Build**.

---

## 1. Approved Architecture Decisions (`1C · 2A · 3C · 4C · 5A`)

| # | Decision | Selected Option | Rationale |
| :--- | :--- | :--- | :--- |
| 1 | Heading Node Model | **1C — Hybrid** | `outlineLevel` (`0` = slide, `1..6` = `H1..H6`) on `TutorialStepEntity` + optional `isDivider` flag for chapter cover/title cards. Single ordered list stays the source of truth. |
| 2 | Depth Limit | **2A — `H1–H6`** | Matches HTML, existing `MarkdownParser` (`1..6`), and PDF outline conventions. Visual indentation is capped at `4` steps with explicit `H1..H6` badges. |
| 3 | Branch Mutations | **3C — Subtree move + safe delete prompt** | Reordering a heading moves its contiguous subtree (with single-slide mode available). Deleting a non-empty heading prompts **Keep slides (promote)** vs **Delete branch**. |
| 4 | UI Surface Rollout | **4C — Shared tree engine across both** | One pure-Kotlin `SlideOutlineTree` engine drives the Tutorials Editor filmstrip, `SlideshowOverviewGridSheet` filtering, and Markdown/manifest round-trip. |
| 5 | Cross-Cutting Tags | **5A — Pure tree first** | Ship `outlineLevel` cleanly without tag schema bloat; revisit tags only if real decks show cross-chapter filtering gaps. |

> **Naming Invariant:** Never reuse `TutorialStepEntity.level` — it already stores the `0–100` open-surface score (`SlideLevel`). Use **`outlineLevel`** (`0..6`) for tree depth.

---

## 2. Google AI Studio Agile Sprint Plan

Each sprint is a **vertical, independently testable slice** so `compile_applet` and JVM unit tests stay green between changes:

- **Sprint 0 — Docs & Contracts** *(Complete)*
  - Record approved ADR (`1C · 2A · 3C · 4C · 5A`), Room v13 migration contract, and test criteria in `docs/SLIDE_HIERARCHY_PLAN.md`, `docs/AGENTS.md`, `docs/DEVELOPER_GUIDE.md`, and `docs/USER_GUIDE.md`.
- **Sprint 1 — Pure-Kotlin Outline Tree Engine (`capture/SlideOutlineTree.kt`)**
  - Stack-based HTML-style tree derivation from `orderIndex`-sorted slides (skipped levels attach directly to the nearest preceding smaller heading; no phantom nodes).
  - Visual indent capping (`MAX_VISUAL_INDENT = 4`), breadcrumbs, contiguous subtree ranges, and `matched/total` descendant counts.
  - Ancestor-preserving + branch-scoped + flat filtering helpers.
  - Pure mutation helpers: `moveSubtree`, `deletePromotingChildren`, `collectSubtreeIndices`, `shiftSubtreeLevel`.
- **Sprint 2 — Room Schema v13 & Repository Subtree Operations**
  - Add `outlineLevel: Int = 0` and `isDivider: Boolean = false` to `TutorialStepEntity`.
  - Add non-destructive `MIGRATION_12_13` in `MobantDatabase` (version `12 → 13`).
  - Add DAO/Repository/Delegate methods: `updateStepOutlineLevel`, `moveStepSubtree`, `deleteHeadingKeepSlides`, `deleteSubtree`, `setSubtreeIncluded`, `shiftSubtreeOutlineLevel`.
- **Sprint 3 — Export & Round-Trip Manifest Parity**
  - Extend `TutorialRepoStepManifest`, `PdfPreviewItem`, `PdfRepoHashAndJson`, `TutorialRepoPayloadEmbedder`, `TutorialPdfImporter`, and `TutorialPdfRepoDelegate` with `outlineLevel` and `isDivider`.
  - **Hash Backwards Compatibility:** Append `"|H<n>"` only when `outlineLevel != 0` and `"|D1"` only when `isDivider == true` so legacy deck hashes stay invariant.
  - Update `TutorialExporter.buildMarkdownWalkthrough` to emit native Markdown heading depth (`#..######`) and clean divider sections.
- **Sprint 4 — Shared UI Components & Editor Tree Integration**
  - `SlideOutlineComponents.kt`: `SlideOutlineBadge` (`H1..H6`, `DIV`), `SlideOutlineBreadcrumbBar`, `StepOutlineEditorPanel` (with `48.dp+` touch targets), and `DeleteHeadingBranchDialog`.
  - Update `TutorialFilmstripRow` & `TutorialFilmstripPane` with indentation, collapse/expand chevrons, `Tree / Flat` toggle, `Collapse / Expand All`, active **Branch Scope** pill, subtree reorder mode, and safe branch delete.
  - Update `TutorialStepEditorPane` with breadcrumbs, outline controls, and branch-aware delete prompt.
  - Update `TitleCardComposerDialog` so section/title cards can pick `H1..H6` and mark themselves as chapter dividers (`isDivider = true`).
- **Sprint 5 — `SlideshowOverviewGridSheet` Hierarchy & Branch-Scope Filtering**
  - Integrate `SlideOutlineTree` into the fullscreen Overview Grid with a **Section Scope** picker strip, `Tree / Flat` toggle, ancestor-preserving search/chip/level filtering, `H1..H6` badges, divider tile styling, and parent breadcrumbs.
- **Sprint 6 — JVM Unit Tests & Build Verification**
  - Add `SlideOutlineTreeTest.kt` covering tree derivation, skipped levels, indent capping, ancestor-preserving & branch-scope filters, subtree moves, promote-on-delete, shift level, and conditional manifest hash round-trip.
  - Verify via `./gradlew :app:testDebugUnitTest --tests "com.example.SlideOutlineTreeTest"` and `compile_applet`.

---

## 3. AI Studio Optimization Checklist

1. **Pure Kotlin first:** Keep tree/filter/mutation math Android-free inside `com.example.capture` so JVM tests run fast without an emulator.
2. **Batch file writes before `compile_applet`:** Complete each sprint's file edits in parallel/sequential batches before compiling to avoid repeated Gradle cold checks.
3. **Never touch `local.properties` or signing configs; never use destructive Room fallback.**
4. **Keep files modular (`< 500` lines)** by placing reusable outline composables in `SlideOutlineComponents.kt` and tree logic in `SlideOutlineTree.kt`.
5. **Preserve existing UI contracts:** Keep `48.dp` touch targets, `Modifier.testTag("snake_case")` identifiers, `MaterialTheme.colorScheme` tokens, and `SlideLevel (0–100)` behavior untouched.
6. **Optional Future Phase (only if requested):** Add native PDF bookmark/outline tree emission when migrating off `android.graphics.pdf.PdfDocument` or writing post-processed PDF catalog outlines, and add lightweight cross-cutting tags if real decks require multi-topic membership.
