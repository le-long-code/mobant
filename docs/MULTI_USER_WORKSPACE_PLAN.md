# Multi-User & Multi-Workspace Implementation Plan (`docs/MULTI_USER_WORKSPACE_PLAN.md`)

Status: **Implemented (Sprints 1–3, verified Sprint 8 — Room v16)**  
Scope: **Local-only on-device users & isolated workspaces** (zero cloud auth required in v1; optional Firebase Firestore + Google Sign-In cloud sync deferred to Sprint 9+).

---

## 1. Goals & Approved Decisions

Enable multiple operators sharing a single Android tablet—or a single operator separating client projects—to maintain distinct profiles, UI tiers, access roles, artifacts, tutorials, bookmarks, and server configurations inside **MOBANT** without cross-project leaks.

| Decision | Chosen Option | Key Rationale |
| :--- | :--- | :--- |
| **Q1. Backend & Auth Model** | **Local-only users (Room + DataStore + AndroidKeyStore)** | Preserves `$0` offline speed, avoids unrequested sign-in walls or cloud provisioning, and cleanly migrates existing Room `v15` installs. |
| **Q2. Isolation Strategy** | **Single Room DB (`v16`) + `workspaceId` scoping + subfolders** | Explicit non-destructive migration backfills legacy rows into `"Personal"`; avoids managing N separate SQLite files while preventing accidental cross-workspace reads. |
| **Q3. UI Tier vs. RBAC Role** | **Separate `UserProfileLevel` from `WorkspaceRole`** | `STARTER`/`MEMBER`/`MASTER` controls UI density; `OWNER`/`EDITOR`/`VIEWER` controls workspace permissions (a power user can be read-only in a shared workspace). |
| **Q4. App-Level Lock** | **Optional salted PBKDF2-SHA256 PIN + `BiometricPrompt`** | Zero friction when unlocked, quick protection on shared tablets, with optional idle auto-lock (`Off / 5m / 15m / 30m`). |

> **Security Realism Note:** Local-only user profiles provide **workflow isolation and casual-sharing privacy**, not a cryptographic boundary against root/ADB access on a single unlocked Android OS account. Teams needing hostile-tenant isolation should pair MOBANT with Android's built-in **Multiple Users / Managed Profiles** or a future Firebase-synced cloud workspace tier.

---

## 2. Schema & Migration Design (`MobantDatabase`, `v15 → v16`)

### New Tables
- **`local_users`:** `id` (PK), `userUid` (unique UUID), `displayName`, `avatarColorKey`, `roleDefaultTier` (`STARTER | MEMBER | MASTER`), `pinHashBase64` (empty when unset), `pinSaltBase64`, `biometricEnabled`, `isAdmin`, `autoLockMinutes`, `createdAtEpochMs`, `lastActiveAtEpochMs`.
- **`workspaces`:** `id` (PK), `workspaceUid` (unique UUID), `name`, `slug`, `accentColorKey`, `isDefault`, `storageSubdir`, `createdByUserId`, `createdAtEpochMs`, `updatedAtEpochMs`.
- **`workspace_memberships`:** Composite PK `(workspaceId, userId)` with foreign keys (`ON DELETE CASCADE`), `role` (`OWNER | EDITOR | VIEWER`), `joinedAtEpochMs`.

### Scoped Columns Added to Existing Tables
All existing workspace-owned tables receive indexed `workspaceId INTEGER NOT NULL DEFAULT 1` (and `ownerUserId INTEGER NOT NULL DEFAULT 1` where authorship matters):
- `workspace_artifacts`
- `pinned_folders`
- `handoff_events`
- `tutorial_projects` (`tutorial_steps` inherits scope via `tutorialId` FK)
- `image_edit_recipes`
- `pdf_edit_recipes`
- `text_documents`
- `remote_servers` (`remote_ssh_snippets`, `remote_https_presets`, and `remote_activity_logs` inherit/scope via `serverId` / `workspaceId`)
- `browser_bookmarks` — unique index updated from `(url)` to composite **`(workspaceId, url)`**
- `browser_downloads`

### Non-Destructive `MIGRATION_15_16` Rules
1. Create `local_users`, `workspaces`, and `workspace_memberships`.
2. Insert `"Default Operator"` (`id = 1`, `isAdmin = 1`, preserving the existing DataStore `UserProfileLevel`) and `"Personal"` workspace (`id = 1`, `isDefault = 1`, `storageSubdir = 'legacy_root'` or mapped UID).
3. Insert `(workspaceId = 1, userId = 1, role = 'OWNER')` into `workspace_memberships`.
4. Add `workspaceId` (default `1`) and indices to all scoped tables and rebuild `browser_bookmarks` with `UNIQUE(workspaceId, url)`.
5. Never use `fallbackToDestructiveMigration()`—every row and relative file path remains intact.

---

## 3. Storage & Secret Isolation

### Partitioned Workspace Directory Layout
- **New workspaces:** `filesDir/mobant_workspace/workspaces/<workspaceUid>/{captures,qr_scans,notes,imports,tutorials}/`
- **Legacy compatibility:** Existing files directly inside `filesDir/mobant_workspace/{captures,...}` remain readable for the migrated `"Personal"` workspace so existing `imageRelativePath` values and embedded PDF manifests stay valid.
- **Canonical path confinement:** Every read/write enforces trailing-separator prefix checking (`candidate.path.startsWith(baseCanonical.path + File.separator)`) to block `..` traversal and sibling-prefix bypasses.

### Vault Namespacing (`RemoteSecretVault`)
- Existing `AndroidKeyStore` AES-256-GCM vault (`remote_secrets_vault.json`, excluded from OS backups) namespaces new keys as:
  - Workspace-scoped secrets: `u:<userId>:w:<workspaceId>:s:<serverUid>`
  - Personal/global secrets: `u:<userId>:global:s:<serverUid>`
- Deleting a user, workspace, or server purges all matching vault aliases atomically.

---

## 4. Session Lifecycle & RBAC Matrix

### `SessionManager` (In-Memory + DataStore Last-Active Pointer)
- Exposes `StateFlow<ActiveSession>` containing `activeUser`, `activeWorkspace`, `activeRole`, `isLocked`, and `lastActivityEpochMs`.
- On user or workspace switch:
  1. Verifies PIN / `BiometricPrompt` if the target profile is locked.
  2. Cancels in-flight workspace-bound jobs (active MCP streams, live capture session if switching away or surfacing a warning prompt).
  3. Re-subscribes all repositories reactively via `flatMapLatest` keyed on `activeWorkspace.id`.
  4. Loads the target user's `UserProfileLevel` & feature overrides.

### Workspace Role Capabilities

| Action | `OWNER` | `EDITOR` | `VIEWER` |
| :--- | :---: | :---: | :---: |
| Browse artifacts, tutorials, bookmarks, logs | Yes | Yes | Yes |
| Capture, edit, import, export, copy out | Yes | Yes | Read/Export only |
| Delete artifacts, projects, or server configs | Yes | Yes (non-admin) | No |
| Manage workspace members & roles | Yes | No | No |
| Rename/delete workspace | Yes | No | No |
| Invoke **read-only** MCP tools (`readOnlyHint`) | Yes | Yes | Yes |
| Invoke **mutating / destructive** MCP tools | Yes | Yes (Safe Mode) | No |

### Cross-Workspace Handoffs
- Artifacts never leak across workspaces automatically.
- Explicit **Copy to Workspace...** / **Move to Workspace...** actions copy/move files safely into the target workspace's `storageSubdir`, insert a scoped `WorkspaceArtifactEntity`, and record the transition in `handoff_events`.

---

## 5. Adaptive UI Surfaces

- **User / Workspace Switcher Pill:** Placed in the top app bar (Compact) and navigation rail header (Medium/Expanded), displaying active workspace accent dot, name, and user avatar initials.
- **Quick Switcher Sheet:** Fast switching between accessible workspaces and local users, plus **Lock Profile**, **New Workspace**, and **Manage Users & Workspaces**.
- **`UsersAndWorkspacesScreen`:** Adaptive split-pane (`>= 720dp`) managing local users, PIN/biometric setup, idle auto-lock, workspace CRUD, membership role assignments, and storage usage indicators.
- **Profile Lock Gate:** Clean Material 3 unlock overlay offering `BiometricPrompt` + numeric PIN fallback and a **Switch User** escape hatch.
- Enforce `48.dp+` touch targets, `Modifier.testTag("snake_case_tag")`, and `BackHandler` on secondary views.

---

## 6. Verification Checklist & Optional Future Path

- **Sprint 1–3 Tests:**
  - `LocalAuthHasherTest`: PBKDF2-SHA256 salt uniqueness, timing-safe comparison, empty/malformed hash handling.
  - `WorkspaceRbacTest`: Full matrix checks across `OWNER` / `EDITOR` / `VIEWER` and UI tiers.
  - `Migration15To16Test`: Verifies existing rows backfill cleanly to `workspaceId = 1` and composite `(workspaceId, url)` bookmark uniqueness works across two workspaces.
  - `WorkspacePathIsolationTest`: Verifies trailing-separator confinement and cross-workspace copy/move integrity.
- **Optional Future Sprint 9B (Cloud Sync):** When cross-device sync or remote team invites are requested, layer **Firebase Firestore** + **Google Sign-In (`CredentialManager`)** on top of `workspaceUid` / `userUid` UUIDs already generated in `v16`.
