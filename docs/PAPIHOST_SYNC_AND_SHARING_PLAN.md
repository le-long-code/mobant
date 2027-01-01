# MOBANT Cloud Sync, Storage Offload & Sharing Plan (`docs/PAPIHOST_SYNC_AND_SHARING_PLAN.md`)

Status: **Implemented (Phase 1 MVP shipped — sidecar `mobant_sync_index.json`, `5 MB` default cap matching `mcp://quotas`, `data/sync/PapiHostSyncEngine.kt`, `PapiHostHubMiniAppScreen` Sync tab, `PapiHostAndSyncTest`)**  
Backend: **`applh.com/mcp`** (`papihost-php-mcp` v1.7.0+, MCP `2025-03-26`, 106 tools)  
Scope: Opt-in **local ↔ remote workspace sync**, **safe local storage offload (cloud stubs)**, and **token-free link sharing** with other users/apps.

---

## 1. Honest Fit & Best-Practice Advice

### What `applh.com/mcp` Handles Well (Confirmed Live on v1.5.0)
- **Documents, tutorials, notes, QR JSONs, exports, and moderate photos/PDFs:** Uses member-isolated `workspace.zip` VFS with `O(1)` SHA-256 ETag checks (`papihost_workspace_vfs_stat`), atomic batch writes (`write_batch` with `if_match` & `ttl_seconds`), and **streaming binary uploads/downloads** (`presign_upload` / `presign_download` with `expected_sha256` and `max_bytes`).
- **Lightweight structured metadata:** Member-isolated **SQLite** (`query_readonly`, `batch`, `backup_to_vfs`) and **KV/TTL** store (`kv_get`/`set`/`incr`/`list`).
- **Token-free sharing:** HMAC-SHA256 signed `presign_download` URLs (`30s`–`24h`) can be opened in any browser, sent via `McpEmailComposerDialog`, or turned into a QR code **without exposing your MCP Bearer token**.

### Real Limits & Anti-Patterns to Avoid
1. **Shared-host `workspace.zip` is NOT a multi-GB video bucket:** Repacking large raw `4K` videos into a ZIP on shared PHP hosting is slow and hits `max_single_file_bytes` / disk quotas. Sync metadata + exports + compressed images by default; cap per-file auto-sync size (e.g., `15–25 MB`, user-configurable) and leave raw videos local/SAF (or pair with S3/R2 later).
2. **Never sync secrets or device auth data:** Explicitly exclude `RemoteSecretVault` (`remote_secrets_vault.json`), `local_users` PBKDF2 PIN hashes, `remote_host_keys`, and unredacted activity logs.
3. **Never delete local files before cryptographic proof:** Evict local bytes *only after* upload returns `2xx` **and** `expected_sha256` (or follow-up `vfs_stat` ETag) matches the local file's SHA-256 digest.
4. **Always use member-scoped tokens on tablets:** Let the server enforce `member_id` isolation rather than shipping an `admin` token to user devices.
5. **Handle `workspace.zip` concurrency & conflicts cleanly:** Always send `if_match` ETag on `write_batch` updates; never silently overwrite divergent edits—save conflicts as `<name>.conflict-<device>-<ts>.<ext>` or prompt the user.
6. **Redact before upload:** Offer/default MOBANT's offline `OcrAndRedactionEngine` PII check before syncing screenshots, PDFs, or OCR text.

---

## 2. Data Layout & Sync Model

### Remote Layout (`workspace.zip` per `member_id`)
```text
mobant/
  workspaces/<workspaceUid>/
    manifest.json               # Sync catalog (items, sha256, size, kind, updatedAt, tombstones)
    files/
      captures/...
      qr_scans/...
      notes/...
      tutorials/...             # Exported PDF, MD, Cropped ZIP, Cutouts ZIP
      imports/...
  shared/                       # Optional TTL-scoped copies (ttl_seconds set on write_batch)
    <shareId>/<sanitizedName>
```

### Local State: Two Options
| Option | Recommendation | Notes |
| :--- | :--- | :--- |
| **Phase 1: Sidecar JSON (`mobant_sync_index.json` per workspace)** | **Recommended for fast rollout** | Zero Room migration (`v17` stays unchanged); tracks `artifactId`, `relativePath`, `remotePath`, `localSha256`, `remoteEtag`, `syncState`, `isOffloaded`, `lastSyncedAt`, `shareExpiresAt`. |
| **Phase 2: Explicit Room `v17 → v18` (`sync_entries` table)** | Optional once scale grows (> 2,000 artifacts or cross-device background workers) | Indexed queries by `(workspaceId, syncState)`, foreign key to `workspace_artifacts`, atomic transactions via `MIGRATION_17_18`. |

### Artifact Sync States
- **`LOCAL_ONLY`** — Never uploaded; full file on tablet.
- **`SYNCED`** — Local copy matches remote SHA-256 ETag.
- **`OFFLOADED_STUB`** — Verified on remote; local full file **deleted** to reclaim storage; lightweight metadata + optional `≤ 256 px` thumbnail cached locally; 1-tap **Restore / Download** re-hydrates into `WorkspaceStorageEngine`.
- **`PENDING_UPLOAD`** / **`CONFLICT`** / **`ERROR`** — Queued for retry or user resolution.

---

## 3. Sync, Offload & Sharing Workflows

### A. Push / Upload (Zero Base64 Bloat)
1. Compute local SHA-256 (streaming `DigestInputStream`, bounded memory) + check `maxAutoSyncBytes` + optional offline PII check (`OcrAndRedactionEngine`).
2. **Text/JSON/MD ≤ 256 KB:** Batch up to ~20 items via `papihost_workspace_vfs_write_batch` with `if_match` ETag and `dry_run: true` validation option.
3. **Binaries (PDF, PNG/JPEG/WEBP, ZIP, > 256 KB):**
   - Call `papihost_workspace_vfs_presign_upload` (`path`, `max_bytes`, `expected_sha256`, `overwrite`, `expires_in_seconds = 900`).
   - Stream directly via `OkHttp` `PUT` (reusing MOBANT's TLS/no-redirect/bounded-retry config — **no** base64 inside JSON-RPC, **no** `Authorization` header sent to the presigned endpoint!).
   - Confirm success via returned digest or `papihost_workspace_vfs_stat`.
4. Update `manifest.json` (`if_match` optimistic lock) and local sync state → **`SYNCED`**.

### B. Free Up Local Storage (Safe Offload)
- **Manual:** File Manager item action **Offload to Cloud** (or bulk **Free Up Space** sheet showing reclaimable MB from `SYNCED` artifacts).
- **Pre-conditions (all mandatory):**
  1. Artifact state is `SYNCED` and `papihost_workspace_vfs_stat` confirms matching `sha256` ETag.
  2. Artifact is **not** actively locked by an open Tutorial capture session or unsaved editor draft.
  3. Generate/keep a small local thumbnail (optional for images/PDFs) so galleries stay browsable offline.
- **Delete & mark `OFFLOADED_STUB`:** Remove original file from `mobant_workspace/workspaces/<workspaceUid>/`, preserve `WorkspaceArtifactEntity` metadata (with `OFFLOADED` badge in Files), and reclaim bytes immediately.

### C. Pull / Restore / Multi-Device Sync
1. Fetch remote `manifest.json` (plus `papihost_workspace_vfs_list(prefix = "mobant/workspaces/<uid>/")`).
2. Diff against local index by `relativePath` + `sha256`:
   - New remote → create `OFFLOADED_STUB` (metadata-only by default to save tablet storage!) with 1-tap **Download**.
   - Local & remote both changed → mark `CONFLICT` and preserve both copies.
   - Deleted remotely → keep local copy and prompt before deleting (soft-delete tombstones first).
3. Download via `papihost_workspace_vfs_presign_download` + streaming `OkHttp` into `WorkspaceStorageEngine` with canonical path checks, size cap, and SHA-256 verification.

### D. Share With Other Users & Apps
1. **Temporary Signed Link (Zero Token Exposure):**
   - Optional: copy artifact to `shared/<shareId>/<file>` with `ttl_seconds` (e.g., `1h`, `24h`, `7d`) so the original workspace path stays untouched and auto-expires.
   - Call `papihost_workspace_vfs_presign_download(expires_in_seconds = ...)` (30s–86400s).
   - Hand off URL cleanly: **Copy Link**, **Android Share Sheet**, **Send Email via MCP** (`McpEmailComposerDialog`, `sandbox: true` default), **Open in Browser**, or **Display QR Code** (reusing existing ZXing dependency!).
2. **Revocation / Hygiene:** Delete the `shared/<shareId>/` entry via `papihost_workspace_vfs_delete` when revoking early (note: already-issued signed URLs remain valid until expiry or file deletion).
3. **Agent / App Interop:** Because files live under predictable paths with SHA-256 ETags and JSON manifests, other MCP-capable apps or AI agents with scoped `member_id` tokens can read `manifest.json`, fetch tutorials/exports, or search UTF-8 notes via `papihost_workspace_vfs_search`.

---

## 4. Phased Implementation Plan

- **Phase 1 — Sync Engine Core & Sidecar Index (0 Room migrations, 0 new deps)**
  - `data/sync/PapiHostSyncModels.kt` — `SyncState`, `SyncEntry`, `SyncPolicy` (`maxFileMb`, `wifiOnly`, `redactPiiPrompt`, `defaultShareTtlSeconds`), `SyncConflict`.
  - `data/sync/PapiHostSyncIndexStore.kt` — atomic JSON sidecar per workspace (`mobant_sync_index.json`) with canonical path validation.
  - `data/sync/PapiHostSyncEngine.kt` — SHA-256 streaming hasher, `presign_upload` / `presign_download` `OkHttp` streamer, `write_batch` text batcher, `if_match` conflict detector, and safe offload verifier (`stat` ETag match required before local delete).
  - Pure-JVM tests (`app/src/test/java/com/example/sync/`) covering ETag diffing, conflict preservation, offload refusal on mismatch, size caps, secret-path exclusion, and canonical path safety.
- **Phase 2 — File Manager & PapiHost Hub UI**
  - Add sync/cloud badges (`LOCAL`, `SYNCED`, `CLOUD STUB`, `CONFLICT`) inside **File Manager** (`ArtifactInspectorPane`).
  - Add actions: **Sync Now**, **Offload to Cloud**, **Download**, **Share Link** (TTL picker: `15m / 1h / 24h`, copy / system share / Email MCP / QR), and **Free Up Space** bulk modal showing reclaimable MB.
  - Add **Sync & Storage** section inside **PapiHost Hub** (`papihost_workspace_status` quota bar, pending queue, conflict resolver).
- **Phase 3 — Background Sync & Optional Cross-Device Polish**
  - Add opt-in `WorkManager` periodic sync (Wi-Fi / unmetered + charging constraints, exponential backoff, respects `X-WS-RateLimit-*`).
  - Optional Room `v17 → v18` (`sync_entries` table with explicit `MIGRATION_17_18`) if workspace sizes grow beyond a couple thousand artifacts.
- **Phase 4 — Large Media Escape Hatch (Only If Needed Later)**
  - If users begin offloading `4K` videos or > 500 MB archives, add an optional **S3-compatible (R2/B2) presigner backend** behind the same `RemoteBlobSyncProvider` interface while keeping metadata/manifests/sharing indexes on `applh.com/mcp`.

---

## 5. Security & Reliability Checklist

- Never sync `remote_secrets_vault.json`, PIN hashes, SSH keys, or raw MCP tokens.
- Prefer **member-scoped** MCP tokens on user tablets; never hardcode `member_id` or tokens in source.
- Validate presigned URLs via `McpUrlAndSecurityValidator` (`https://` only, block metadata IPs, strip `Authorization` headers when calling presigned URLs).
- Enforce streaming size caps on both upload and download, canonical path checks on restore, and SHA-256 verification before marking `SYNCED` or deleting local bytes during offload.
- Enforce `VIEWER` RBAC (read/download only; block push/offload/delete/share-write) and Safe Mode confirmation for bulk offload/delete operations.
- Zero new broad Android storage permissions (`PickVisualMedia` + SAF + app-private workspace only).
