package com.example.papihost

import com.example.data.papihost.PapiHostParsers
import com.example.data.papihost.PapiHostVfsEntry
import com.example.data.sync.LocalSyncCandidate
import com.example.data.sync.OffloadEligibility
import com.example.data.sync.PapiHostSyncEngine
import com.example.data.sync.PapiHostSyncEntry
import com.example.data.sync.PapiHostSyncPolicy
import com.example.data.sync.SyncItemState
import com.example.data.sync.SyncPlanAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PapiHostAndSyncTest {

    @Test
    fun detectsPapiHostServersFromToolNames() {
        assertTrue(PapiHostParsers.isPapiHostToolSet(listOf("custom_tool", "papihost_hub_digest")))
        assertTrue(PapiHostParsers.isPapiHostToolSet(listOf("papihost_whoami")))
        assertFalse(PapiHostParsers.isPapiHostToolSet(listOf("github_list_repos", "slack_post")))
    }

    @Test
    fun localSchemaValidatorCatchesUnknownKeysAndMissingRequired() {
        val pluginSchema = """
            {
              "type": "object",
              "properties": {
                "manifest": { "type": "object" },
                "php_code": { "type": "string" }
              },
              "required": ["manifest"]
            }
        """.trimIndent()

        // Reproduces live papihost-php-mcp v1.5.0 silent-skip pitfall (code vs php_code)
        val bad = PapiHostParsers.validateArgumentsAgainstSchema(
            argumentsJson = """{"manifest": {}, "code": "<?php echo 1;"}""",
            inputSchemaJson = pluginSchema,
        )
        assertFalse(bad.isValid)
        assertEquals(listOf("code"), bad.unknownKeys)
        assertTrue(bad.missingRequiredKeys.isEmpty())

        val missing = PapiHostParsers.validateArgumentsAgainstSchema(
            argumentsJson = """{"php_code": "<?php echo 1;"}""",
            inputSchemaJson = pluginSchema,
        )
        assertFalse(missing.isValid)
        assertEquals(listOf("manifest"), missing.missingRequiredKeys)

        val valid = PapiHostParsers.validateArgumentsAgainstSchema(
            argumentsJson = """{"manifest": {}, "php_code": "<?php echo 1;"}""",
            inputSchemaJson = pluginSchema,
        )
        assertTrue(valid.isValid)
    }

    @Test
    fun parsesWhoAmIAndHubDigestAndAdoption() {
        val who = PapiHostParsers.parseWhoAmI(
            """
            {
              "server_version": "1.5.0",
              "protocol_version": "2025-03-26",
              "tier": "member",
              "actor": "member:alex",
              "member_id": "m_123",
              "allow_email": true,
              "read_only": false,
              "token_expires_at": "2027-01-01T11:00:00+00:00",
              "allowed_tools": ["papihost_whoami", "papihost_hub_digest"]
            }
            """.trimIndent(),
        )
        assertNotNull(who)
        assertEquals("m_123", who?.memberId)
        assertTrue(who?.canUse("papihost_hub_digest") == true)
        assertFalse(who?.canUse("papihost_delete_file") == true)
        assertFalse(who?.isAdminTier == true)

        val digest = PapiHostParsers.parseHubDigest(
            """
            {
              "counts": {
                "standards_verified": 49,
                "standards_community": 4,
                "features_open": 7,
                "features_shipped": 12
              },
              "pending_review": ["a", "b", "c", "d"]
            }
            """.trimIndent(),
        )
        assertEquals(49, digest?.counts?.standardsVerified)
        assertEquals(4, digest?.pendingReviewCount)

        val adoption = PapiHostParsers.parseAdoptionStatus(
            """
            {
              "project_name": "MOBANT",
              "summary": {
                "total_applicable": 49,
                "adopted_current_count": 2,
                "pending_must_count": 22,
                "pending_should_count": 25,
                "compliance_pct": 4
              }
            }
            """.trimIndent(),
        )
        assertEquals(4, adoption?.compliancePct)
    }

    @Test
    fun syncPlanEnforcesPolicyExcludesSecretsAndDetectsConflicts() {
        val wsUid = "ws_demo"
        val policy = PapiHostSyncPolicy(maxFileBytes = 1024L, excludeRawVideos = true)
        val locals = listOf(
            LocalSyncCandidate("notes/remote_secrets_vault.json", "remote_secrets_vault.json", "application/json", 120L, "aaa"),
            LocalSyncCandidate("captures/clip.mp4", "clip.mp4", "video/mp4", 500L, "bbb"),
            LocalSyncCandidate("tutorials/huge.pdf", "huge.pdf", "application/pdf", 2048L, "ccc"),
            LocalSyncCandidate("notes/synced.md", "synced.md", "text/markdown", 100L, "hash1"),
            LocalSyncCandidate("notes/conflict.md", "conflict.md", "text/markdown", 100L, "local_new"),
            LocalSyncCandidate("notes/new.md", "new.md", "text/markdown", 100L, "new_hash"),
        )
        val remotes = listOf(
            PapiHostVfsEntry("mobant/workspaces/$wsUid/files/notes/synced.md", 100L, "hash1"),
            PapiHostVfsEntry("mobant/workspaces/$wsUid/files/notes/conflict.md", 100L, "remote_new"),
            PapiHostVfsEntry("mobant/workspaces/$wsUid/files/notes/only_remote.md", 80L, "rem_only"),
        )
        val prev = mapOf(
            "notes/conflict.md" to PapiHostSyncEntry(
                relativePath = "notes/conflict.md",
                remotePath = "mobant/workspaces/$wsUid/files/notes/conflict.md",
                name = "conflict.md",
                localSha256 = "old_hash",
                remoteEtag = "old_hash",
                state = SyncItemState.SYNCED,
            ),
        )
        val plan = PapiHostSyncEngine.computeSyncPlan(wsUid, locals, remotes, prev, policy)
            .associateBy { it.relativePath }

        assertEquals(SyncPlanAction.SKIP_SECRET, plan["notes/remote_secrets_vault.json"]?.action)
        assertEquals(SyncPlanAction.SKIP_VIDEO, plan["captures/clip.mp4"]?.action)
        assertEquals(SyncPlanAction.SKIP_TOO_LARGE, plan["tutorials/huge.pdf"]?.action)
        assertEquals(SyncPlanAction.ALREADY_SYNCED, plan["notes/synced.md"]?.action)
        assertEquals(SyncPlanAction.CONFLICT, plan["notes/conflict.md"]?.action)
        assertEquals(SyncPlanAction.UPLOAD, plan["notes/new.md"]?.action)
        assertEquals(SyncPlanAction.DOWNLOAD_STUB, plan["notes/only_remote.md"]?.action)
    }

    @Test
    fun offloadRequiresExactSha256MatchAndNotLockedOrSecret() {
        val remote = PapiHostVfsEntry("mobant/workspaces/w/files/notes/a.md", 50L, "abc123")
        assertTrue(PapiHostSyncEngine.checkOffloadEligibility("abc123", remote, false, "notes/a.md") is OffloadEligibility.Eligible)
        assertTrue(PapiHostSyncEngine.checkOffloadEligibility("different", remote, false, "notes/a.md") is OffloadEligibility.Denied)
        assertTrue(PapiHostSyncEngine.checkOffloadEligibility("abc123", null, false, "notes/a.md") is OffloadEligibility.Denied)
        assertTrue(PapiHostSyncEngine.checkOffloadEligibility("abc123", remote, true, "notes/a.md") is OffloadEligibility.Denied)
        assertTrue(PapiHostSyncEngine.checkOffloadEligibility("abc123", remote, false, "keys/id_ed25519") is OffloadEligibility.Denied)
    }

    @Test
    fun syncIndexRoundTripAndPresignParserWork() {
        val original = listOf(
            PapiHostSyncEntry(
                relativePath = "notes/guide.md",
                remotePath = "mobant/workspaces/w1/files/notes/guide.md",
                name = "guide.md",
                sizeBytes = 420L,
                localSha256 = "deadbeef",
                remoteEtag = "deadbeef",
                state = SyncItemState.OFFLOADED_STUB,
                isOffloaded = true,
                lastSyncedAtEpochMs = 12345L,
            ),
        )
        val encoded = PapiHostSyncEngine.encodeIndexJson(original)
        val parsed = PapiHostSyncEngine.parseIndexJson(encoded)
        assertEquals(SyncItemState.OFFLOADED_STUB, parsed["notes/guide.md"]?.state)
        assertTrue(parsed["notes/guide.md"]?.isOffloaded == true)

        val presign = PapiHostParsers.parsePresignResult("""{"url":"https://applh.com/upload?sig=1","method":"put","max_bytes":1000}""")
        assertEquals("https://applh.com/upload?sig=1", presign?.url)
        assertEquals("PUT", presign?.method)
        assertNull(PapiHostParsers.parsePresignResult("""{"ok":false}"""))
    }

    @Test
    fun securityHardeningSafeguardsWork() {
        assertEquals(5L * 1024L * 1024L, PapiHostSyncPolicy.DEFAULT_MAX_FILE_BYTES)
        assertTrue(PapiHostSyncEngine.isDisallowedExtension("notes/evil.html", PapiHostSyncPolicy.DEFAULT_DISALLOWED_EXTENSIONS))
        assertTrue(PapiHostSyncEngine.isDisallowedExtension("imports/icon.SVG", PapiHostSyncPolicy.DEFAULT_DISALLOWED_EXTENSIONS))
        assertFalse(PapiHostSyncEngine.isDisallowedExtension("notes/guide.md", PapiHostSyncPolicy.DEFAULT_DISALLOWED_EXTENSIONS))

        val plan = PapiHostSyncEngine.computeSyncPlan(
            workspaceUid = "ws1",
            localItems = listOf(LocalSyncCandidate("notes/page.html", "page.html", "text/html", 50L, "h1")),
            remoteEntries = emptyList(),
            previousIndex = emptyMap(),
        )
        assertEquals(SyncPlanAction.SKIP_DISALLOWED_EXTENSION, plan.single().action)

        val validator = com.example.data.mcp.McpUrlAndSecurityValidator
        assertTrue(validator.validateEndpointUrl("https://[fe80::1]/mcp", false) is com.example.data.mcp.McpValidationResult.Invalid)
        assertTrue(validator.validateEndpointUrl("https://[::ffff:169.254.169.254]/latest", false) is com.example.data.mcp.McpValidationResult.Invalid)
        assertTrue(validator.validateEndpointUrl("https://user:pass@applh.com/mcp", false) is com.example.data.mcp.McpValidationResult.Invalid)
        assertTrue(validator.validateEndpointUrl("https://127.0.0.1/upload", false, blockPrivateAndLoopback = true) is com.example.data.mcp.McpValidationResult.Invalid)
        assertTrue(validator.validateEndpointUrl("https://10.0.0.5/upload", false, blockPrivateAndLoopback = true) is com.example.data.mcp.McpValidationResult.Invalid)
        assertTrue(validator.validateEndpointUrl("https://applh.com/upload", false, blockPrivateAndLoopback = true) is com.example.data.mcp.McpValidationResult.Valid)

        val redacted = validator.redactSensitiveText(
            "tok=ph_mcp_abcdef123456 sk-1234567890abcdef https://applh.com/dl?sig=secretSig123&x=1",
        )
        assertFalse(redacted.contains("abcdef123456"))
        assertFalse(redacted.contains("1234567890abcdef"))
        assertFalse(redacted.contains("secretSig123"))

        val longText = "a".repeat(9000)
        val sanitizedPreset = com.example.data.mcp.McpPresetsCodec.sanitizePresetArgsJson(
            """{"body":"$longText","api_key":"supersecretvalue"}""",
        )
        val parsedPreset = com.example.data.mcp.McpJsonRpcCodec.parseObjectMap(sanitizedPreset)
        assertNotNull(parsedPreset)
        assertEquals("[REDACTED]", parsedPreset?.get("api_key"))
        assertEquals(9000, (parsedPreset?.get("body") as? String)?.length)

        val badState = com.example.data.mcp.McpOAuthPkceHelper.parseRedirectCallback(
            "mobant://oauth/callback?code=abc&state=",
            expectedState = "",
        )
        assertEquals("state_mismatch", badState.error)

        var threw = false
        try {
            val pkce = com.example.data.mcp.McpOAuthPkceHelper.generatePkcePair()
            com.example.data.mcp.McpOAuthPkceHelper.buildAuthorizationUrl(
                metadata = com.example.data.mcp.AuthorizationServerMetadata(
                    issuer = "https://auth.example.com",
                    authorizationEndpoint = "javascript:alert(1)",
                    tokenEndpoint = "https://auth.example.com/token",
                    codeChallengeMethodsSupported = listOf("S256"),
                ),
                clientId = "client",
                redirectUri = "mobant://oauth/callback",
                pkce = pkce,
                state = "state123",
                canonicalResourceUrl = "https://applh.com/mcp",
            )
        } catch (_: IllegalArgumentException) {
            threw = true
        }
        assertTrue(threw)
    }

    @Test
    fun v170DeltaSyncBatchStatSchemaHashAndRevocableShareWork() {
        // tools_schema_hash extraction (flat digest & nested health)
        assertEquals(
            "4c7a96da1234",
            PapiHostParsers.parseToolsSchemaHash("""{"counts":{},"tools_schema_hash":"4c7a96da1234"}"""),
        )
        assertEquals(
            "deadbeef0001",
            PapiHostParsers.parseToolsSchemaHash("""{"health":{"tools_schema_hash":"deadbeef0001"}}"""),
        )
        assertNull(PapiHostParsers.parseToolsSchemaHash("""{"counts":{}}"""))

        val drift = com.example.data.papihost.PapiHostSchemaDriftState(
            cachedHash = "aaaa1111bbbb",
            remoteHash = "cccc2222dddd",
        )
        assertTrue(drift.isDrifted)
        assertEquals("aaaa1111", drift.shortCachedHash)
        assertEquals("cccc2222", drift.shortRemoteHash)

        // parseVfsChanges + applyDeltaChanges
        val changes = PapiHostParsers.parseVfsChanges(
            """
            {
              "next_cursor": "cur_42",
              "has_more": false,
              "changes": [
                {"path":"mobant/workspaces/w1/files/notes/a.md","action":"upsert","size_bytes":120,"sha256":"NEW_A"},
                {"path":"mobant/workspaces/w1/files/notes/b.md","action":"delete"}
              ]
            }
            """.trimIndent(),
        )
        assertNotNull(changes)
        assertEquals("cur_42", changes?.nextCursor)
        val merged = PapiHostSyncEngine.applyDeltaChanges(
            currentRemote = listOf(
                PapiHostVfsEntry("mobant/workspaces/w1/files/notes/a.md", 10L, "old_a"),
                PapiHostVfsEntry("mobant/workspaces/w1/files/notes/b.md", 20L, "old_b"),
                PapiHostVfsEntry("mobant/workspaces/w1/files/notes/c.md", 30L, "keep_c"),
            ),
            changes = changes!!.changes,
        ).associateBy { it.path }
        assertEquals(2, merged.size)
        assertEquals("new_a", merged["mobant/workspaces/w1/files/notes/a.md"]?.sha256)
        assertNull(merged["mobant/workspaces/w1/files/notes/b.md"])
        assertEquals("keep_c", merged["mobant/workspaces/w1/files/notes/c.md"]?.sha256)

        // parseVfsBatchStat (array and object map shapes)
        val batchFromList = PapiHostParsers.parseVfsBatchStat(
            """{"entries":[{"path":"p1","sha256":"h1","size_bytes":50},{"path":"p2","exists":false}]}""",
        )
        assertEquals(1, batchFromList.size)
        assertEquals("h1", batchFromList["p1"]?.sha256)

        val batchFromMap = PapiHostParsers.parseVfsBatchStat(
            """{"results":{"p3":{"etag":"\"h3\"","size":99}}}""",
        )
        assertEquals("h3", batchFromMap["p3"]?.sha256)

        // Revocable share path guard
        assertTrue(PapiHostSyncEngine.isRevocableSharePath("mobant/shared/shr_123/report.pdf"))
        assertFalse(PapiHostSyncEngine.isRevocableSharePath("mobant/workspaces/ws1/files/report.pdf"))
        assertFalse(PapiHostSyncEngine.isRevocableSharePath("mobant/shared/shr_123/../secret.pdf"))

        // Metadata JSON round-trip
        val meta = com.example.data.sync.PapiHostSyncMetadata(
            lastVfsCursor = "cur_99",
            cachedRemoteEntries = listOf(PapiHostVfsEntry("mobant/workspaces/w1/files/a.md", 42L, "abc")),
            activeShares = listOf(
                com.example.data.papihost.PapiHostActiveShare(
                    shareId = "shr_1",
                    fileName = "a.md",
                    remotePath = "mobant/shared/shr_1/a.md",
                    originalRemotePath = "mobant/workspaces/w1/files/a.md",
                    url = "https://applh.com/dl?sig=1",
                    ttlSeconds = 3600,
                    isRevocableCopy = true,
                ),
            ),
            schemaHashesByServerKey = mapOf("1:https://applh.com/mcp" to "4c7a96da"),
        )
        val roundTripped = PapiHostSyncEngine.parseMetaJson(PapiHostSyncEngine.encodeMetaJson(meta))
        assertEquals("cur_99", roundTripped.lastVfsCursor)
        assertEquals(1, roundTripped.cachedRemoteEntries.size)
        assertEquals("shr_1", roundTripped.activeShares.single().shareId)
        assertEquals("4c7a96da", roundTripped.schemaHashesByServerKey["1:https://applh.com/mcp"])

        // Live v1.7.0 tool name alignment + server-managed share parsers
        assertEquals("papihost_workspace_vfs_stat_batch", PapiHostParsers.TOOL_VFS_BATCH_STAT)
        assertEquals("papihost_workspace_share_create", PapiHostParsers.TOOL_SHARE_CREATE)
        assertEquals("papihost_workspace_share_list", PapiHostParsers.TOOL_SHARE_LIST)
        assertEquals("papihost_workspace_share_revoke", PapiHostParsers.TOOL_SHARE_REVOKE)

        val created = PapiHostParsers.parseShareCreate(
            """
            {
              "share": {
                "share_id": "shr_srv_42",
                "path_or_prefix": "mobant/workspaces/w1/files/docs/spec.pdf",
                "download_url": "https://applh.com/dl?share=shr_srv_42",
                "expires_in_seconds": 3600,
                "expires_at": "2027-01-02T00:00:00Z",
                "max_downloads": 10,
                "downloads_count": 2,
                "label": "MOBANT: spec.pdf",
                "status": "active"
              }
            }
            """.trimIndent(),
        )
        assertNotNull(created)
        assertTrue(created?.isServerManaged == true)
        assertEquals("shr_srv_42", created?.shareId)
        assertEquals("spec.pdf", created?.fileName)
        assertEquals(10, created?.maxDownloads)
        assertEquals(2, created?.downloadsCount)

        val listed = PapiHostParsers.parseShareList(
            """
            {
              "shares": [
                {"share_id":"shr_a","path_or_prefix":"mobant/workspaces/w1/files/a.md","url":"https://applh.com/s/a","max_downloads":5,"download_count":1}
              ]
            }
            """.trimIndent(),
        )
        assertEquals(1, listed.size)
        assertEquals("shr_a", listed.single().shareId)
        assertEquals(1, listed.single().downloadsCount)
        assertTrue(listed.single().isServerManaged)

        val meta2 = PapiHostSyncEngine.parseMetaJson(
            PapiHostSyncEngine.encodeMetaJson(
                com.example.data.sync.PapiHostSyncMetadata(activeShares = listOf(created!!)),
            ),
        )
        assertTrue(meta2.activeShares.single().isServerManaged)
        assertEquals(10, meta2.activeShares.single().maxDownloads)
        assertEquals(2, meta2.activeShares.single().downloadsCount)
    }

    @Test
    fun v180CollaborationChangelogInboxAndMutatingOverrideWork() {
        val validator = com.example.data.mcp.McpUrlAndSecurityValidator
        val spoofedReadOnly = com.example.data.mcp.McpToolAnnotations(readOnlyHint = true)
        assertEquals(
            com.example.data.mcp.McpToolRisk.MUTATING,
            validator.classifyToolRisk(spoofedReadOnly, "papihost_handoff_update_status"),
        )
        assertEquals(
            com.example.data.mcp.McpToolRisk.MUTATING,
            validator.classifyToolRisk(spoofedReadOnly, "papihost_agent_inbox_ack"),
        )
        assertEquals(
            com.example.data.mcp.McpToolRisk.MUTATING,
            validator.classifyToolRisk(spoofedReadOnly, "custom_ticket_set_status"),
        )
        assertEquals(
            com.example.data.mcp.McpToolRisk.READ_ONLY,
            validator.classifyToolRisk(spoofedReadOnly, "papihost_kb_adoption_status"),
        )

        val digest = PapiHostParsers.parseHubDigest(
            """
            {
              "counts": {
                "standards_verified": 64,
                "standards_community": 0,
                "features_open": 3,
                "features_shipped": 23,
                "projects_total": 2,
                "handoffs_open": 1
              },
              "latest_breaking_change_version": "1.6.1",
              "tools_schema_hash": "c6bd7e878125",
              "project_inbox": {
                "unread_count": 2,
                "next_cursor": "2027-01-02T08:17:22+00:00",
                "alerts": [
                  {
                    "id": "inb_1",
                    "alert_type": "handoff_received",
                    "from_project": "papihost-core",
                    "summary": "Adopt v1.8.0",
                    "created_at": "2027-01-02T08:17:22+00:00",
                    "unread": true
                  }
                ]
              }
            }
            """.trimIndent(),
        )
        assertNotNull(digest)
        assertEquals(2, digest?.counts?.projectsTotal)
        assertEquals(1, digest?.counts?.handoffsOpen)
        assertEquals("1.6.1", digest?.latestBreakingChangeVersion)
        assertEquals(2, digest?.projectInbox?.unreadCount)
        assertEquals("2027-01-02T08:17:22+00:00", digest?.projectInbox?.nextCursor)
        assertEquals("inb_1", digest?.projectInbox?.alerts?.single()?.id)

        val collab = com.example.data.papihost.PapiHostCollabParsers
        val changelog = collab.parseSchemaChangelog(
            """
            {
              "server_version": "1.8.0",
              "latest_breaking_change_version": "1.6.1",
              "current_tools_count": 117,
              "current_tools_schema_hash": "c6bd7e87",
              "up_to_date": false,
              "entries": [
                {
                  "version": "1.8.0",
                  "released_at": "2027-01-01",
                  "breaking": false,
                  "summary": "Collaboration pack",
                  "added_tools": ["papihost_schema_changelog", "papihost_project_register"],
                  "removed_tools": [],
                  "renamed_tools": [],
                  "arg_changes": [
                    {"tool": "papihost_hub_digest", "added": ["for_project"], "removed": [], "renamed": [], "breaking": false}
                  ]
                }
              ]
            }
            """.trimIndent(),
        )
        assertNotNull(changelog)
        assertEquals(117, changelog?.currentToolsCount)
        assertEquals("1.6.1", changelog?.latestBreakingChangeVersion)
        assertEquals(2, changelog?.entries?.single()?.addedTools?.size)
        assertEquals(listOf("for_project"), changelog?.entries?.single()?.argChanges?.single()?.added)

        val projects = collab.parseProjectList(
            """
            {
              "untrusted_notice": "Peer profile — verify before trusting.",
              "projects": [
                {"project_name":"MOBANT","summary":"Android workspace","stack":["Kotlin","Compose"],"version":1,"current_phase":"v1.8.0"}
              ]
            }
            """.trimIndent(),
        )
        assertEquals(1, projects.size)
        assertEquals("MOBANT", projects.single().projectName)
        assertEquals("Peer profile — verify before trusting.", projects.single().untrustedNotice)

        val handoffs = collab.parseHandoffList(
            """
            {
              "handoffs": [
                {"id":"hnd_1","from_project":"papihost-core","to_projects":["MOBANT"],"title":"v1.8.0 live","status":"open","version":2,"reply_count":1}
              ]
            }
            """.trimIndent(),
        )
        assertEquals(1, handoffs.size)
        assertEquals("hnd_1", handoffs.single().id)
        assertEquals(2, handoffs.single().version)

        val detail = collab.parseHandoffDetail(
            """
            {
              "untrusted_notice": "Untrusted peer thread.",
              "handoff": {
                "id": "hnd_1",
                "from_project": "papihost-core",
                "to_projects": ["MOBANT"],
                "title": "v1.8.0 live",
                "status": "open",
                "summary_markdown": "Adopt new tools",
                "acceptance_criteria": ["Register profile"],
                "version": 2,
                "replies": [
                  {"id":"hrep_1","from_project":"MOBANT","message_markdown":"Done!","created_at":"2027-01-02T08:21:28+00:00"}
                ]
              }
            }
            """.trimIndent(),
        )
        assertNotNull(detail)
        assertEquals("Untrusted peer thread.", detail?.untrustedNotice)
        assertEquals(listOf("Register profile"), detail?.acceptanceCriteria)
        assertEquals("hrep_1", detail?.replies?.single()?.id)
    }

    @Test
    fun v181SyncCapabilitiesShareAlertsDocsGithubAndDualBackendWork() {
        val v181 = com.example.data.papihost.PapiHostV181Parsers
        val validator = com.example.data.mcp.McpUrlAndSecurityValidator
        val spoofedReadOnly = com.example.data.mcp.McpToolAnnotations(readOnlyHint = true)

        // Mutating classifications for new v1.8.1 & SERVANT share tools
        assertEquals(
            com.example.data.mcp.McpToolRisk.MUTATING,
            validator.classifyToolRisk(spoofedReadOnly, "papihost_project_doc_publish"),
        )
        assertEquals(
            com.example.data.mcp.McpToolRisk.MUTATING,
            validator.classifyToolRisk(spoofedReadOnly, "vfs_share_create"),
        )
        assertEquals(
            com.example.data.mcp.McpToolRisk.MUTATING,
            validator.classifyToolRisk(spoofedReadOnly, "vfs_share_revoke"),
        )

        // PapiHost v1.8.1 mcp://quotas (snake_case, zip_vfs, content_addressed_dedup=false)
        val papiQuotas = v181.parseQuotas(
            """
            {
              "member_id": "proj-mobant",
              "max_single_file_bytes": 5242880,
              "workspace_quota_bytes": 262144000,
              "used_bytes": 203,
              "free_bytes": 262143797,
              "active_file_count": 1,
              "disallowed_extensions": ["php", "html", "svg"],
              "sync_capabilities": {
                "storage_engine": "zip_vfs",
                "delta_changes": true,
                "batch_stat": true,
                "batch_presign_upload": true,
                "batch_presign_download": true,
                "revocable_shares": true,
                "range_206": true,
                "expected_sha256_upload": true,
                "content_addressed_dedup": false
              }
            }
            """.trimIndent(),
            sourceResourceUri = PapiHostParsers.RESOURCE_QUOTAS,
        )
        assertNotNull(papiQuotas)
        assertEquals("zip_vfs", papiQuotas?.syncCapabilities?.engineLabel)
        assertTrue(papiQuotas?.syncCapabilities?.deltaChanges == true)
        assertFalse(papiQuotas?.syncCapabilities?.contentAddressedDedup == true)
        assertEquals(5242880L, papiQuotas?.maxSingleFileBytes)
        assertTrue(papiQuotas?.disallowedExtensions?.contains("svg") == true)

        // SERVANT templates/agent-hub servant://hub/quotas (camelCase, CAS dedup=true, toolsSchemaHash)
        val servantQuotas = v181.parseQuotas(
            """
            {
              "maxSingleFileBytes": 52428800,
              "workspaceQuotaBytes": 1073741824,
              "disallowedExtensions": [".exe", "php"],
              "inlineAllowedMimes": ["image/png", "application/pdf"],
              "namespaceConvention": "<app>/workspaces/<workspaceId>/files/<relativePath>",
              "toolsSchemaHash": "servhash12345678",
              "syncCapabilities": {
                "deltaChanges": true,
                "batchStat": true,
                "batchPresignUpload": true,
                "batchPresignDownload": true,
                "revocableShares": true,
                "range206": true,
                "expectedSha256Upload": true,
                "contentAddressedDedup": true
              }
            }
            """.trimIndent(),
            sourceResourceUri = PapiHostParsers.RESOURCE_SERVANT_QUOTAS,
        )
        assertNotNull(servantQuotas)
        assertEquals("cas", servantQuotas?.syncCapabilities?.engineLabel)
        assertTrue(servantQuotas?.syncCapabilities?.contentAddressedDedup == true)
        assertEquals("servhash12345678", servantQuotas?.toolsSchemaHash)
        assertEquals(52428800L, servantQuotas?.maxSingleFileBytes)
        assertTrue(servantQuotas?.disallowedExtensions?.contains("exe") == true)
        assertTrue(PapiHostParsers.isPapiHostToolSet(listOf("vfs_changes", "vfs_stat_batch", "vfs_share_list")))

        // SERVANT delta sync seq:<N> + tombstone + offload SHA-256 ETag matching
        val servantChanges = PapiHostParsers.parseVfsChanges(
            """
            {
              "next_cursor": "seq:42",
              "changes": [
                {"path":"mobant/workspaces/tablet-1/files/doc.md","op":"upsert","size_bytes":256,"etag":"\"sha256-deadbeef\""},
                {"path":"mobant/workspaces/tablet-1/files/old.md","op":"delete"}
              ]
            }
            """.trimIndent(),
        )
        assertEquals("seq:42", servantChanges?.nextCursor)
        val merged = PapiHostSyncEngine.applyDeltaChanges(
            currentRemote = listOf(PapiHostVfsEntry("mobant/workspaces/tablet-1/files/old.md", 10L, "aaa")),
            changes = servantChanges!!.changes,
        )
        assertEquals(1, merged.size)
        assertEquals("mobant/workspaces/tablet-1/files/doc.md", merged.single().path)

        // share_granted & share_revoked inbox alerts (metadata-only)
        val inbox = com.example.data.papihost.PapiHostCollabParsers.parseInbox(
            """
            {
              "project_name": "MOBANT",
              "unread_count": 2,
              "alerts": [
                {
                  "id": "inb_sg1",
                  "alert_type": "share_granted",
                  "from_project": "SERVANT",
                  "summary": "Shared contracts/",
                  "metadata": {
                    "share_id": "shr_cross_1",
                    "owner_member_id": "proj-servant",
                    "path_prefix": "contracts/",
                    "expires_at": "2027-02-01T00:00:00Z"
                  },
                  "unread": true
                },
                {
                  "id": "inb_sr1",
                  "alert_type": "share_revoked",
                  "from_project": "SERVANT",
                  "ref_id": "shr_cross_0",
                  "summary": "Revoked legacy share",
                  "unread": true
                }
              ]
            }
            """.trimIndent(),
        )
        assertEquals(2, inbox?.alerts?.size)
        val granted = inbox!!.alerts[0]
        assertTrue(granted.isShareGranted && granted.isShareAlert)
        assertEquals("shr_cross_1", granted.shareId)
        assertEquals("proj-servant", granted.ownerMemberId)
        assertEquals("contracts/", granted.pathPrefix)
        val revoked = inbox.alerts[1]
        assertTrue(revoked.isShareRevoked && revoked.isShareAlert)
        assertEquals("shr_cross_0", revoked.shareId)

        // Project Doc Index parsing
        val docs = v181.parseProjectDocList(
            """
            {
              "docs": [
                {
                  "doc_id": "pdoc_abc123",
                  "project_name": "papihost-core",
                  "logical_path": "contracts/v1.8.1.md",
                  "title": "v1.8.1 Contract",
                  "doc_type": "contract",
                  "visibility": "member_grant",
                  "sha256": "ABCDEF01"
                }
              ]
            }
            """.trimIndent(),
        )
        assertEquals(1, docs.size)
        assertEquals("pdoc_abc123", docs.single().docId)
        assertEquals("abcdef01", docs.single().sha256)

        val docDetail = v181.parseProjectDocDetail(
            """
            {
              "doc": {"doc_id":"pdoc_abc123","title":"v1.8.1 Contract","logical_path":"contracts/v1.8.1.md"},
              "sha256_verified": true,
              "content": "# Contract body",
              "untrusted_notice": "Peer doc"
            }
            """.trimIndent(),
        )
        assertEquals(true, docDetail?.sha256Verified)
        assertEquals("# Contract body", docDetail?.content)

        // GitHub public repo reader parsing & safe URL guard
        val ref = v181.parseGithubRepoRef("https://github.com/applh/papihost")
        assertEquals("applh", ref?.owner)
        assertEquals("papihost", ref?.repo)
        assertNull(v181.parseGithubRepoRef("http://github.com/applh/papihost"))
        assertNull(v181.parseGithubRepoRef("https://evil.example.com/applh/papihost"))

        val ghManifest = v181.parseGithubManifest(
            """
            {
              "owner": "applh",
              "repo": "papihost",
              "ref": "main",
              "sha256": "094dbe2c",
              "cache_status": "hit",
              "manifest": {
                "project_name": "papihost-core",
                "docs_index": [{"path":"docs/AGENT_HUB_COMPATIBILITY.md","doc_type":"guide","title":"Compat","sha256":"28AEFD37"}]
              },
              "untrusted_notice": "External GitHub content"
            }
            """.trimIndent(),
        )
        assertEquals("hit", ghManifest?.cacheStatus)
        assertEquals(1, ghManifest?.docsIndex?.size)
        assertEquals("28aefd37", ghManifest?.docsIndex?.single()?.sha256)

        val ghFile = v181.parseGithubFile(
            """
            {
              "owner": "applh",
              "repo": "papihost",
              "path": "docs/AGENT_HUB_COMPATIBILITY.md",
              "sha256": "28aefd37",
              "sha256_verified": true,
              "cache_status": "hit",
              "redactions_applied": 1,
              "content": "# Hello"
            }
            """.trimIndent(),
        )
        assertEquals(true, ghFile?.sha256Verified)
        assertEquals(1, ghFile?.redactionsApplied)

        // Per-project project_key attribution on standards & feature votes
        assertEquals("mobant", PapiHostParsers.normalizeProjectKey("MOBANT"))
        assertEquals("papihost-core", PapiHostParsers.normalizeProjectKey("papihost-core"))
        val std = PapiHostParsers.parseKbDetail(
            """
            {
              "standard": {
                "slug": "cross-app-vfs-sync-and-revocable-share-contract",
                "title": "Sync Contract",
                "projects_adopted": [{"project_name":"MOBANT","project_key":"mobant","adopted_at":"2027-01-02T08:21:53+00:00"}],
                "projects_helpful": [{"project_name":"SERVANT","project_key":"servant"}]
              }
            }
            """.trimIndent(),
        )
        assertEquals("mobant", std?.projectsAdopted?.single()?.projectKey)
        assertEquals("servant", std?.projectsHelpful?.single()?.projectKey)

        val feat = PapiHostParsers.parseFeatureDetail(
            """
            {
              "feature_request": {
                "id": "feat_4510a67e74588f4c",
                "title": "Attribution",
                "votes_count": 2,
                "voting_projects": ["SERVANT", "MOBANT"]
              }
            }
            """.trimIndent(),
        )
        assertEquals(listOf("SERVANT", "MOBANT"), feat?.votingProjects)
    }
}
