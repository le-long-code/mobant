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
}
