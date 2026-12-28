# MCP Servers Client Implementation Plan (`docs/MCP_SERVERS_PLAN.md`)

Status: **Implemented (Sprints 4–7, verified Sprint 8 — Room v17)**  
Mini-App ID: `MiniAppId.MCP_SERVERS` (`route = "mcp_servers"`)  
Scope: **Standalone MCP Client (Inspector, Resource Browser & Safe Tool Runner)** — zero cloud LLM tokens required in v1. Optional **Firebase AI Logic (Gemini)** agentic tool-calling is planned for Sprint 9A.

---

## 1. Goals & Approved Decisions

Connect **MOBANT** directly to real **Model Context Protocol (MCP)** servers from an Android tablet—reusing existing `OkHttp` and `JSch` dependencies for **~0 MB added native APK weight** and **$0/year baseline cost**.

| Decision | Chosen Option | Key Rationale |
| :--- | :--- | :--- |
| **Q1. Role** | **MCP Client only** (no on-device LAN server host) | Avoids background HTTP server battery/lifecycle fragility and minimizes tablet attack surface. |
| **Q2. Transports** | **Streamable HTTP** + **SSH-tunneled `stdio`** | Covers both modern remote/cloud MCP endpoints and homelab/dev-machine CLI MCP servers via existing `JSch` TOFU-pinned SSH connections. |
| **Q3. Execution Mode** | **Standalone Inspector & Tool Runner first** | Lets operators validate discovery, JSON schemas, secrets, and Safe Mode approvals at `$0` cost before layering Gemini tool-calling later. |
| **Q4. Secret Scope** | **Workspace-scoped (default) or Personal/Global** | Keeps client credentials separated per project while allowing personal dev tools to follow a user across their workspaces. |

---

## 2. Protocol & Security Best Practices (Current MCP Spec)

### 1. Streamable HTTP Transport (Modern MCP Standard)
- Uses a **single HTTP endpoint** accepting `POST` JSON-RPC 2.0 requests (replacing legacy dual-endpoint HTTP+SSE).
- Handles both `Content-Type: application/json` direct responses and request-scoped `Content-Type: text/event-stream` (SSE) progress/notification streams terminating in the final JSON-RPC response.
- Propagates protocol version metadata and client capabilities cleanly on `initialize` and subsequent calls, with explicit per-request coroutine cancellation and timeouts.

### 2. OAuth 2.1 & Bearer Auth Hygiene
- **Phase A (Bearer Token):** Simple personal access token / API key stored strictly in `RemoteSecretVault` (`AndroidKeyStore` AES-256-GCM) and sent only via `Authorization: Bearer <token>` over HTTPS.
- **Phase B (OAuth 2.1 + PKCE):**
  - Handle `401 Unauthorized` `WWW-Authenticate` discovery via **RFC 9728** Protected Resource Metadata.
  - Enforce **PKCE with `S256`** code challenge via Android Custom Tabs (abort immediately if `code_challenge_methods_supported` omits `S256`).
  - Include **RFC 8707 Resource Indicators** (`resource=<canonical-mcp-url>`) during authorization and token exchange so tokens are cryptographically bound to a single MCP server.
  - **No Token Passthrough:** Never forward one MCP server's token to another server or embed tokens inside exported logs/traces.

### 3. Transport & Network Safeguards
- **HTTPS by default:** Reject `cleartext http://` unless the user explicitly enables `allowCleartextHttp` for a trusted LAN/homelab endpoint.
- **URL Validation:** Allow only `http://` and `https://` schemes (block `file:`, `javascript:`, `data:`, `content:`, `intent:`); warn/block link-local cloud metadata endpoints (e.g., `169.254.169.254`).
- **Response Size Caps:** Guard memory on tablets with bounded streaming caps (5 MB JSON/text responses, 50 MB resource downloads into `/imports/mcp`).
- **Strict Redaction:** Strip `Authorization`, `Cookie`, `Set-Cookie`, `X-Api-Key`, Bearer strings, and password-like JSON fields before writing `mcp_activity_logs` or exporting traces.

### 4. SSH-Tunneled `stdio` Safeguards
- Reuses MOBANT's existing `RemoteServerEntity`, `SshSftpEngine`, and **strict TOFU host-key pinning** (`evaluateTofuStatus`). Host-key mismatch blocks execution immediately.
- Launches MCP processes over `JSch` `ChannelExec` using newline-delimited JSON-RPC 2.0 over `stdin` / `stdout` (capturing `stderr` separately for diagnostics).
- Accepts **separate `executable` and `args` list fields** and applies strict POSIX single-quote escaping—never interpolating untrusted tool arguments into shell command strings.
- Sends cooperative cancellation and closes the `ChannelExec` stream cleanly when leaving a workspace, canceling a call, or switching users.

### 5. Human-in-the-Loop Safe Mode
- Every MCP tool without explicit annotation **`readOnlyHint: true`** (or flagged `destructiveHint: true`) is classified as **Mutating**.
- When `safeModeEnabled = true` (default ON), invoking a mutating tool shows a confirmation modal displaying:
  - Active **Workspace** & **User**
  - **MCP Server** name & endpoint/host
  - **Tool Name** & risk badge (`READ-ONLY` / `MUTATING` / `DESTRUCTIVE`)
  - Pretty-printed, redacted **JSON arguments preview**
- `VIEWER` workspace roles are blocked from executing mutating tools even with Safe Mode confirmation.

---

## 3. Data Schema (`MobantDatabase`, `v16 → v17`)

- **`mcp_servers`:**
  - `id` (PK), `serverUid` (UUID), `workspaceId` (nullable for personal/global scope), `ownerUserId`
  - `name`, `transportType` (`STREAMABLE_HTTP | SSH_STDIO`), `endpointUrl`, `allowCleartextHttp`
  - `linkedRemoteServerId` (nullable FK to `remote_servers`), `stdioCommand`, `stdioArgsJson`
  - `authMode` (`NONE | BEARER | OAUTH_PKCE`), `secretKeyAlias`, `customHeadersJson` (non-secret header names/values only)
  - `safeModeEnabled` (default `true`), `timeoutSeconds` (default `30`), `status` (`IDLE | CONNECTED | AUTH_REQUIRED | FAILED`), `lastLatencyMs`, `lastConnectedAtEpochMs`, `serverInfoJson`, `createdAtEpochMs`, `updatedAtEpochMs`
- **`mcp_cached_capabilities`:**
  - `id` (PK), `serverId` (FK cascade), `kind` (`TOOL | RESOURCE | PROMPT`), `name`, `title`, `description`, `schemaJson`, `annotationsJson`, `cachedAtEpochMs`
- **`mcp_activity_logs`:**
  - `id` (PK), `workspaceId`, `userId`, `serverId`, `serverName`, `kind` (`CONNECT | LIST | TOOL_CALL | RESOURCE_READ | PROMPT_GET`), `targetName`, `status` (`SUCCESS | FAILED | CANCELLED | DENIED`), `durationMs`, `payloadSizeBytes`, `redactedSummary`, `timestampEpochMs`

> All tokens, API keys, custom auth headers, and OAuth refresh tokens live exclusively inside `RemoteSecretVault` under `u:<userId>:w:<workspaceId>:s:<serverUid>` (or `u:<userId>:global:s:<serverUid>`).

---

## 4. Module Architecture

- **Pure-Kotlin Protocol Core (`data/mcp/`):**
  - `McpModels.kt` — server config, capability metadata, JSON-RPC 2.0 request/response/error envelopes, tool call results, annotations (`readOnlyHint`, `destructiveHint`, `idempotentHint`).
  - `McpJsonRpcCodec.kt` — strict serialization/parsing of `initialize`, `notifications/initialized`, `tools/list`, `tools/call`, `resources/list`, `resources/read`, `prompts/list`, `prompts/get`, and `notifications/cancelled`.
  - `McpUrlAndSecurityValidator.kt` — URL scheme/TLS/metadata checks, POSIX argument quoting for SSH `stdio`, Safe Mode classification, and header/payload redaction.
  - `McpSchemaFormModel.kt` — converts JSON Schema (`object`, `string`, `integer`, `number`, `boolean`, `enum`, `required`) into Compose form state with client-side validation + Raw JSON fallback toggle.
- **Transports (`data/mcp/`):**
  - `McpTransport.kt` — common coroutine interface (`initialize`, `sendRequest`, `sendNotification`, `close`).
  - `StreamableHttpMcpTransport.kt` — `OkHttp` `POST` client supporting JSON and incremental SSE framing, streaming caps, and RFC 9728 `WWW-Authenticate` extraction.
  - `McpOAuthPkceHelper.kt` — PKCE `S256` generator, RFC 9728 metadata parser, RFC 8707 `resource` parameter builder, and Custom Tabs redirect handler.
  - `SshStdioMcpTransport.kt` — reuses `JSch` session management + TOFU verification from `data/remote/` to frame newline-delimited JSON-RPC over `ChannelExec`.
- **Repository (`data/repository/McpRepository.kt`):**
  - Wired through `AppContainer`, scoped by `SessionManager`, enforces `WorkspaceRole` checks, writes redacted `mcp_activity_logs`, and persists large tool/resource outputs into `/imports/mcp` via `WorkspaceStorageEngine`.
- **Adaptive UI (`ui/mcp/`):**
  - `McpServersMiniAppScreen` — split-pane (`>= 720dp`) server directory + tabbed inspector (**Tools / Resources / Prompts / Activity**).
  - `McpServerFormDialog` — Streamable HTTP vs. SSH `stdio` setup, workspace vs. personal scope toggle, TLS opt-in warning, Vault token input, and Safe Mode switch.
  - `McpToolRunnerPane` — auto-generated schema form, Raw JSON toggle, Safe Mode confirmation modal, live cancel button, structured output viewer, **Copy**, **Save to Workspace**, and **Open in Text Studio** handoffs.

---

## 5. Verification & Future Gemini Agent Loop

- **Pure-JVM Unit Tests (Sprints 4–6):**
  - JSON-RPC 2.0 round-trip & malformed/error payload handling.
  - SSE chunked event parsing (multi-line `data:`, comments, premature EOF, size cap).
  - URL scheme blocking, cleartext gate, metadata IP warning, and log redaction.
  - POSIX argument quoting safety for SSH `stdio`.
  - JSON Schema form generation & required-field validation.
  - OAuth PKCE `S256` challenge math & RFC 9728 header parsing.
- **Optional Sprint 9A (Gemini + MCP Orchestration):**
  - When explicitly requested, provision **Firebase AI Logic** (`Firebase.ai`) + **App Check**.
  - Convert cached `mcp_cached_capabilities` (`TOOL` entries) into bounded Gemini `FunctionDeclaration` schemas (routing only user-selected servers to keep prompt tokens tight), run local PII redaction first, and keep **Safe Mode** confirmation gates active before executing any tool call requested by Gemini.

---

## 6. Sprint 8B — Live-Server Hardening, Large-Catalog UX & Telemetry (`Room v17`, No Migration)

Validated against a real-world 72-tool Streamable HTTP server (`papihost-php-mcp` v1.4.0, MCP `2025-03-26`), Sprint 8B upgrades MOBANT's standalone MCP client without altering the Room `v17` database schema or adding native APK weight:

| Enhancement | Layer | Key Design |
| :--- | :--- | :--- |
| **`initialize.instructions` & Token Expiry** | `McpModels`, `McpJsonRpcCodec`, `McpServersMiniAppScreen` | Parses `instructions` from `initialize`, extracts optional ISO-8601 expiry timestamps (API 24+ pure-JVM UTC parsing), persists inside existing `mcp_servers.serverInfoJson`, and shows a compact banner with `EXPIRING SOON` (< 24h) / `EXPIRED` warning pills. |
| **HTTP Rate-Limit Telemetry** | `StreamableHttpMcpTransport`, `McpServersController`, `McpServersMiniAppScreen` | Reads `X-WS-RateLimit-*` (with `X-RateLimit-*` fallback) response headers, surfaces `Quota remaining/limit` in the server header, and highlights low-quota states (≤ 10% remaining or ≤ 10 requests). |
| **Large-Catalog Tool Browser** | `McpServersUiState`, `McpToolBrowserBar`, `McpToolRunnerPane` | Replaces the single horizontal chip strip with a searchable tool list, risk/capability filter chips (`All`, `Read-Only`, `Mutating`, `Destructive`, `Dry-Run`), auto-grouped namespace prefix chips (when ≥ 8 tools share a prefix), and `IDEM` / `OPEN-WORLD` / `DRY-RUN` micro-badges. |
| **First-Class `dry_run` Safety** | `McpSchemaFormModel`, `McpToolRunnerPane`, `McpServerFormDialog` | Detects boolean `dry_run` parameters in tool schemas, defaults `dry_run` to `true` in forms for safer exploration, adds a **Preview (Dry Run)** button in the runner, and offers a one-tap **Dry Run** button directly inside the Safe Mode confirmation modal. |
| **Collapsible Large Forms & Untyped JSON** | `McpSchemaFormModel`, `McpToolRunnerPane` | Auto-collapses optional parameters when a tool exposes > 5 fields (keeping required fields front-and-center) and renders untyped JSON fields (missing `type`, e.g., KV values) with explicit JSON-value guidance. |
| **Text vs. Structured JSON Viewer** | `McpJsonRpcCodec`, `McpServersUiState`, `McpToolRunnerPane` | Parses `outputSchema` from `tools/list`, preserves `structuredContent` separately from combined text in `McpOutputPayload`, and adds a **Text / Structured JSON** toggle on `McpOutputCard` (copying/saving respects the active view). |

### Companion Backend Workflow Alignment
When connected to a shared-host workspace MCP server (e.g., `papihost-php-mcp` or equivalent), operators should use **least-privilege, short-lived, read-only or member-scoped Bearer tokens** stored strictly in `RemoteSecretVault`—never chat-pasted `admin` tokens. MOBANT remains read-safe by default through `VIEWER` RBAC gates, Safe Mode approvals, and `dry_run` previews.

### Sprint 8B Verification Additions
- Pure-JVM tests covering `initialize.instructions` + ISO-8601 UTC expiry classification (`ACTIVE` / `EXPIRING_SOON` / `EXPIRED`), `serverInfoJson` round-trip & legacy row compatibility, `outputSchema` parsing, `dry_run` detection/defaulting/injection, untyped JSON schema fields, tool filtering & prefix extraction, and loopback `X-WS-RateLimit-*` / `X-RateLimit-*` header capture.

---

## 7. Sprint 8C — Saved Tool Presets, Hub Quick-Actions Card & Cross-App "Send to MCP" (`Room v17`, No Migration)

Builds daily-workflow leverage across *any* MCP server (and pairs cleanly with `applh.com/mcp` `papihost_forms_validate`, `papihost_plugins_validate`, and status/quota checks) with **zero Room schema migrations** (`v17` unchanged) and **zero hardcoded credentials**:

| Feature | Layer | Key Design |
| :--- | :--- | :--- |
| **Saved Tool Presets (`McpPresetStore`)** | `data/mcp/McpPresetsAndHandoff.kt`, `McpServersUiState`, `McpServersController` | Stores workspace-scoped tool presets (name, serverId/name, toolName, redacted default args JSON, `pinToHub`, `lastRunEpochMs`, `isReadOnly`) in a lightweight `SharedPreferences` JSON store (`mobant_mcp_presets`). Secret-like keys are redacted via `McpUrlAndSecurityValidator.redactJsonForLog` before saving. |
| **Hub MCP Quick-Actions Card** | `ui/hub/HubMcpQuickActionsCard.kt`, `ui/hub/HubMiniAppScreen.kt` | Compact read-safe Hub status card rendered when the active workspace has configured MCP servers or pinned presets: displays connected/configured count, active server quota/expiry indicators, one-tap **pinned preset** chips (enforcing `VIEWER` RBAC & Safe Mode confirmation modals), and an **Open MCP** shortcut. |
| **Cross-App "Send to MCP" Handoff Bus** | `MiniAppContracts`, `HandoffRouter`, `MobantHandoffCoordinator`, `McpPresetsAndSendSheet` | Adds `HandoffAction.SendToMcpTool` across **Files** (artifact inspector), **Text Studio** (active document text), and **Camera** (decoded QR payload). Opens a non-auto-executing target picker sheet that suggests matching tools (e.g., `forms_validate` for `form.json`, `plugins_validate` for `plugin.json`/`plugin.php`, URL/JSON/text heuristics for generic servers), prefills the best parameter, and routes execution through **Open in Runner** or **Run Now** (with Safe Mode). |
| **Scoped Token Hygiene** | Docs & UI guidance | Reminds operators never to hardcode or reuse chat-shared `admin` tokens; store least-privilege, short-lived Bearer tokens exclusively inside `RemoteSecretVault`. |

### Sprint 8C Verification Additions
- Pure-JVM tests (`McpPresetsAndHandoffTest.kt`) covering preset JSON round-trip, workspace scoping, secret redaction before persistence, `suggestMatchingTools` (`form.json` → `forms_validate`, `plugin.json`/`plugin.php` → `plugins_validate`, URL/text fallbacks), and `prefillArgumentsJson` parameter selection.

---

## 8. Sprint 8D — Schema-Driven "Send Email via MCP" Composer (`Room v17`, No Migration)

Adds safe, reusable outbound email workflows on top of any MCP server that exposes email-sending tools (including `applh.com/mcp` with `allow_email` token scope and `email_idempotency_sandbox` protections), with **zero Room schema migrations** (`v17` unchanged) and **zero hardcoded credentials or tool names**:

| Feature | Layer | Key Design |
| :--- | :--- | :--- |
| **Dynamic Email Tool Discovery & Schema Mapping** | `data/mcp/McpEmailComposer.kt` | Pure-JVM `McpEmailHelper.findEmailTools(tools)` discovers outbound email tools from any server's `tools/list` schema (matching email/mail/smtp send verbs or `to`/`recipient` + `subject` parameters while ignoring read/list/delete tools). Maps `to`/`cc` (string or array), `subject`, `body`/`text`/`html`, `idempotency_key`, and `sandbox`/`dry_run` automatically. |
| **Anti-Duplicate & Sandbox-First Safety** | `McpEmailComposer.kt`, `McpEmailComposerDialog.kt` | Generates a per-draft UUID **`idempotency_key`** (with one-tap regenerate) so tablet retries never double-send, defaults **`sandbox` / `dry_run` ON** when supported by the tool schema, warns (non-blocking) if the body appears to contain a token/API key/password, and always routes execution through `McpServersController.requestToolInvocation(...)` (**Safe Mode** confirmation + `VIEWER` RBAC block). |
| **Email Templates via `McpPresetStore`** | `McpEmailComposerDialog.kt`, `McpServersController.kt` | Reuses Sprint 8C's `McpPresetStore` (`mobant_mcp_presets`) so users can save redacted email templates (optionally pinned to the Hub) without adding any Room tables. |
| **Cross-App Email Entry Points** | `McpServersMiniAppScreen`, `McpToolRunnerPane`, `ArtifactInspectorPane`, `TextEditorMiniAppScreen`, `MobantApp` | Launches the global `McpEmailComposerDialog` from the MCP server header (**Compose Email** when email tools exist), **MCP Output Card** (**Email**), **File Manager** (`Email (MCP)` when an MCP server is configured), and **Text Studio** (overflow menu → `Email via MCP`). |
| **Token Scope Hygiene** | Docs & UI guidance | Recommends a dedicated, short-lived Bearer token scoped with `allow_email` only (stored exclusively inside `RemoteSecretVault`) rather than a broad `admin` token. |

### Future Sprint 8E / 9 Roadmap (Optional)
- Read-only inbox triage (if a connected server exposes inbox/list tools), companion `applh.com` `vfs` diff/sync shortcuts, and optional Sprint 9A **Firebase AI Logic (Gemini)** drafting/tool-calling with Safe Mode gates intact.

### Sprint 8D Verification Additions
- Pure-JVM tests (`McpEmailComposerTest.kt`) covering dynamic email tool discovery (including rejecting read-only inbox/delete tools), schema mapping (array vs. string recipients, `sandbox`/`dry_run`, `idempotency_key`), recipient parsing/validation, draft validation, payload JSON generation, and secret-in-body detection warnings.



