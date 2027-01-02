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
}
