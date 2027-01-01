package com.example.data.mcp

import android.content.Context
import android.content.Intent
import android.net.Uri
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import org.bouncycastle.util.encoders.UrlBase64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request

data class PkcePair(
    val codeVerifier: String,
    val codeChallenge: String,
    val method: String = "S256",
)

data class WwwAuthenticateChallenge(
    val scheme: String = "",
    val realm: String? = null,
    val resourceMetadataUrl: String? = null,
    val scope: String? = null,
    val error: String? = null,
)

data class ProtectedResourceMetadata(
    val resource: String,
    val authorizationServers: List<String>,
    val scopesSupported: List<String>,
)

data class AuthorizationServerMetadata(
    val issuer: String,
    val authorizationEndpoint: String,
    val tokenEndpoint: String,
    val codeChallengeMethodsSupported: List<String>,
) {
    val supportsS256: Boolean
        get() = codeChallengeMethodsSupported.any { it.equals("S256", ignoreCase = true) }
}

data class OAuthTokenResult(
    val accessToken: String,
    val refreshToken: String = "",
    val tokenType: String = "Bearer",
    val expiresInSeconds: Long? = null,
    val scope: String = "",
)

data class OAuthRedirectResult(
    val code: String?,
    val state: String?,
    val error: String?,
    val errorDescription: String?,
)

/**
 * Pure-Kotlin OAuth 2.1 + PKCE (`S256`) helper implementing:
 * - RFC 7636 PKCE (`S256` mandatory; aborts if server omits `S256`)
 * - RFC 9728 Protected Resource Metadata discovery from `WWW-Authenticate`
 * - RFC 8707 Resource Indicators (`resource=<canonical-mcp-url>`)
 */
object McpOAuthPkceHelper {

    private val secureRandom = SecureRandom()
    private val paramRegex = Regex("""([a-zA-Z_][a-zA-Z0-9_\-]*)\s*=\s*(?:"([^"]*)"|([^\s,]+))""")

    fun generatePkcePair(): PkcePair {
        val bytes = ByteArray(32)
        secureRandom.nextBytes(bytes)
        val verifier = base64UrlEncode(bytes)
        return PkcePair(
            codeVerifier = verifier,
            codeChallenge = computeS256Challenge(verifier),
            method = "S256",
        )
    }

    fun computeS256Challenge(codeVerifier: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(codeVerifier.toByteArray(StandardCharsets.US_ASCII))
        return base64UrlEncode(digest)
    }

    fun generateState(): String {
        val bytes = ByteArray(24)
        secureRandom.nextBytes(bytes)
        return base64UrlEncode(bytes)
    }

    fun base64UrlEncode(bytes: ByteArray): String =
        String(UrlBase64.encode(bytes), StandardCharsets.US_ASCII).trimEnd('.')

    fun parseWwwAuthenticateHeader(headerValue: String?): WwwAuthenticateChallenge {
        if (headerValue.isNullOrBlank()) return WwwAuthenticateChallenge()
        val trimmed = headerValue.trim()
        val scheme = trimmed.substringBefore(' ').trim()
        val params = mutableMapOf<String, String>()
        paramRegex.findAll(trimmed).forEach { match ->
            val key = match.groupValues[1].lowercase()
            val value = match.groupValues[2].ifEmpty { match.groupValues[3] }
            params[key] = value
        }
        return WwwAuthenticateChallenge(
            scheme = scheme,
            realm = params["realm"],
            resourceMetadataUrl = params["resource_metadata"],
            scope = params["scope"],
            error = params["error"],
        )
    }

    fun parseProtectedResourceMetadata(json: String): ProtectedResourceMetadata? {
        val map = McpJsonRpcCodec.parseObjectMap(json) ?: return null
        val resource = (map["resource"] as? String).orEmpty()
        val servers = (map["authorization_servers"] as? List<*>).orEmpty()
            .mapNotNull { (it as? String)?.trim()?.takeIf(String::isNotEmpty) }
        val scopes = (map["scopes_supported"] as? List<*>).orEmpty()
            .mapNotNull { (it as? String)?.trim()?.takeIf(String::isNotEmpty) }
        return ProtectedResourceMetadata(
            resource = resource,
            authorizationServers = servers,
            scopesSupported = scopes,
        )
    }

    fun parseAuthorizationServerMetadata(json: String): AuthorizationServerMetadata? {
        val map = McpJsonRpcCodec.parseObjectMap(json) ?: return null
        val authEndpoint = (map["authorization_endpoint"] as? String)?.trim().orEmpty()
        val tokenEndpoint = (map["token_endpoint"] as? String)?.trim().orEmpty()
        if (authEndpoint.isEmpty() || tokenEndpoint.isEmpty()) return null
        val methods = (map["code_challenge_methods_supported"] as? List<*>).orEmpty()
            .mapNotNull { (it as? String)?.trim()?.takeIf(String::isNotEmpty) }
        return AuthorizationServerMetadata(
            issuer = (map["issuer"] as? String).orEmpty(),
            authorizationEndpoint = authEndpoint,
            tokenEndpoint = tokenEndpoint,
            codeChallengeMethodsSupported = methods,
        )
    }

    /**
     * Validates that the authorization server advertises `S256` and returns the authorization URL
     * including RFC 8707 `resource` indicator.
     */
    fun buildAuthorizationUrl(
        metadata: AuthorizationServerMetadata,
        clientId: String,
        redirectUri: String,
        pkce: PkcePair,
        state: String,
        canonicalResourceUrl: String,
        scopes: List<String> = emptyList(),
        allowCleartextHttp: Boolean = false,
    ): String {
        require(metadata.supportsS256) {
            "OAuth server does not advertise required PKCE S256 support. Aborting for security."
        }
        val authEndpointCheck = McpUrlAndSecurityValidator.validateEndpointUrl(
            rawUrl = metadata.authorizationEndpoint,
            allowCleartextHttp = allowCleartextHttp,
            blockPrivateAndLoopback = !allowCleartextHttp,
        )
        require(authEndpointCheck is McpValidationResult.Valid) {
            (authEndpointCheck as? McpValidationResult.Invalid)?.reason
                ?: "Invalid OAuth authorization endpoint."
        }
        val query = linkedMapOf(
            "response_type" to "code",
            "client_id" to clientId,
            "redirect_uri" to redirectUri,
            "code_challenge" to pkce.codeChallenge,
            "code_challenge_method" to "S256",
            "state" to state,
            "resource" to canonicalResourceUrl,
        )
        val joinedScopes = scopes.filter { it.isNotBlank() }.joinToString(" ")
        if (joinedScopes.isNotBlank()) {
            query["scope"] = joinedScopes
        }
        val encodedQuery = query.entries.joinToString("&") { (k, v) ->
            "${urlEncode(k)}=${urlEncode(v)}"
        }
        val separator = if (metadata.authorizationEndpoint.contains("?")) "&" else "?"
        return "${metadata.authorizationEndpoint}$separator$encodedQuery"
    }

    fun parseRedirectCallback(callbackUri: String, expectedState: String): OAuthRedirectResult {
        val uri = runCatching { URI(callbackUri) }.getOrNull()
            ?: return OAuthRedirectResult(null, null, "invalid_uri", "Malformed redirect URI.")
        val params = parseQueryString(uri.rawQuery)
        val returnedState = params["state"]
        val error = params["error"]
        if (error != null) {
            return OAuthRedirectResult(null, returnedState, error, params["error_description"])
        }
        val expectedBytes = expectedState.toByteArray(StandardCharsets.UTF_8)
        val returnedBytes = returnedState?.toByteArray(StandardCharsets.UTF_8) ?: ByteArray(0)
        if (expectedState.isBlank() || returnedState.isNullOrBlank() || !MessageDigest.isEqual(expectedBytes, returnedBytes)) {
            return OAuthRedirectResult(null, returnedState, "state_mismatch", "OAuth state mismatch; possible CSRF.")
        }
        return OAuthRedirectResult(
            code = params["code"],
            state = returnedState,
            error = null,
            errorDescription = null,
        )
    }

    suspend fun fetchMetadataJson(
        client: OkHttpClient,
        url: String,
        allowCleartextHttp: Boolean = false,
    ): String = withContext(Dispatchers.IO) {
        val valid = McpUrlAndSecurityValidator.validateEndpointUrl(
            rawUrl = url,
            allowCleartextHttp = allowCleartextHttp,
            blockPrivateAndLoopback = !allowCleartextHttp,
        )
        if (valid is McpValidationResult.Invalid) {
            throw McpTransportException.NetworkError(valid.reason)
        }
        val req = Request.Builder().url(url).get().header("Accept", "application/json").build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw McpTransportException.NetworkError("Metadata fetch failed: HTTP ${resp.code}")
            }
            val stream = resp.body?.byteStream()
                ?: throw McpTransportException.ProtocolError(null, "Empty OAuth metadata body.")
            McpSseFrameParser.readBoundedUtf8(stream, maxBytes = 256 * 1024L)
        }
    }

    suspend fun exchangeCodeForTokens(
        client: OkHttpClient,
        tokenEndpoint: String,
        clientId: String,
        redirectUri: String,
        authorizationCode: String,
        codeVerifier: String,
        canonicalResourceUrl: String,
        allowCleartextHttp: Boolean = false,
    ): OAuthTokenResult = withContext(Dispatchers.IO) {
        val valid = McpUrlAndSecurityValidator.validateEndpointUrl(
            rawUrl = tokenEndpoint,
            allowCleartextHttp = allowCleartextHttp,
            blockPrivateAndLoopback = !allowCleartextHttp,
        )
        if (valid is McpValidationResult.Invalid) {
            throw McpTransportException.NetworkError(valid.reason)
        }
        val formBody = FormBody.Builder()
            .add("grant_type", "authorization_code")
            .add("code", authorizationCode)
            .add("redirect_uri", redirectUri)
            .add("client_id", clientId)
            .add("code_verifier", codeVerifier)
            .add("resource", canonicalResourceUrl)
            .build()
        val req = Request.Builder()
            .url(tokenEndpoint)
            .post(formBody)
            .header("Accept", "application/json")
            .build()
        client.newCall(req).execute().use { resp ->
            val raw = resp.body?.byteStream()?.let {
                McpSseFrameParser.readBoundedUtf8(it, maxBytes = 256 * 1024L)
            }.orEmpty()
            if (!resp.isSuccessful) {
                val safeMsg = McpUrlAndSecurityValidator.redactSensitiveText(raw, maxChars = 200)
                throw McpTransportException.NetworkError("Token exchange failed (HTTP ${resp.code}): $safeMsg")
            }
            val map = McpJsonRpcCodec.parseObjectMap(raw)
                ?: throw McpTransportException.ProtocolError(null, "Invalid OAuth token JSON response.")
            val accessToken = (map["access_token"] as? String)?.takeIf { it.isNotBlank() }
                ?: throw McpTransportException.ProtocolError(null, "OAuth response missing access_token.")
            OAuthTokenResult(
                accessToken = accessToken,
                refreshToken = (map["refresh_token"] as? String).orEmpty(),
                tokenType = (map["token_type"] as? String)?.ifBlank { "Bearer" } ?: "Bearer",
                expiresInSeconds = (map["expires_in"] as? Number)?.toLong(),
                scope = (map["scope"] as? String).orEmpty(),
            )
        }
    }

    fun openAuthorizationInBrowser(
        context: Context,
        authUrl: String,
        allowCleartextHttp: Boolean = false,
    ): Boolean {
        val check = McpUrlAndSecurityValidator.validateEndpointUrl(
            rawUrl = authUrl,
            allowCleartextHttp = allowCleartextHttp,
            blockPrivateAndLoopback = !allowCleartextHttp,
        )
        if (check is McpValidationResult.Invalid) return false
        return runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(authUrl)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    private fun urlEncode(value: String): String =
        URLEncoder.encode(value, StandardCharsets.UTF_8.name())

    private fun parseQueryString(rawQuery: String?): Map<String, String> {
        if (rawQuery.isNullOrBlank()) return emptyMap()
        return rawQuery.split('&').mapNotNull { pair ->
            val eq = pair.indexOf('=')
            if (eq <= 0) return@mapNotNull null
            val key = java.net.URLDecoder.decode(pair.substring(0, eq), StandardCharsets.UTF_8.name())
            val value = java.net.URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8.name())
            key to value
        }.toMap()
    }
}
