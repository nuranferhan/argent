package com.argent.gateway.security

/** Framework-free request rules (rate-limit buckets and body size), so they can be unit tested. */
object RequestPolicy {
    private const val DEFAULT_MAX_BODY_BYTES = 256L * 1024
    // BIST replay accepts a 2 MiB CSV; JSON escaping can grow it.
    private const val CSV_MAX_BODY_BYTES = 5L * 1024 * 1024
    private val BODY_METHODS = setOf("POST", "PUT", "PATCH", "DELETE")

    /**
     * Routing ignores empty segments and decodes percent escapes, so limits must be chosen from the same form.
     * Otherwise "//api/v1/auth/login" or "/api/v1/auth/%6Cogin" would skip the strict bucket.
     */
    fun normalizePath(rawPath: String): String =
        "/" + rawPath.split('/').filter { it.isNotEmpty() }.joinToString("/") { segment ->
            runCatching { java.net.URLDecoder.decode(segment.replace("+", "%2B"), "UTF-8") }.getOrDefault(segment)
        }

    fun rateLimitFor(path: String, method: String): Pair<String, Int> =
        when (path) {
            // Account/device buckets apply in the route. This IP bucket is deliberately
            // looser for households and carrier-grade NAT users behind shared addresses.
            "/api/v1/auth/login" -> "auth:login" to 60
            "/api/v1/auth/register" -> "auth:register" to 10
            "/api/v1/auth/password/forgot" -> "auth:password-forgot" to 5
            "/api/v1/auth/password/reset", "/account/reset-password" -> "auth:password-reset" to 10
            "/api/v1/auth/email/verification/request" -> "auth:email-verification" to 3
            "/api/v1/auth/account-deletion/request" -> "auth:account-deletion" to 3
            // The HTML form sends the same e-mail as the API route and needs the same protection.
            "/account-deletion" -> if (method == "POST") "auth:account-deletion" to 3 else "page:account-deletion" to 30
            "/account/verify", "/account/delete" -> "auth:account-action" to 20
            "/api/v1/account", "/api/v1/account/reset-paper" -> "auth:password-confirm" to 10
            "/api/v1/auth/google/nonce" -> "auth:google-nonce" to 10
            "/api/v1/auth/google" -> "auth:google" to 10
            "/api/v1/auth/register/invitation" -> "auth:invitation" to 10
            "/api/v1/auth/refresh" -> "auth:refresh" to 20
            "/api/v1/assistant/chat" -> "api:assistant" to 20
            else ->
                if (method == "GET") {
                    // The desktop terminal polls several read endpoints every second. A single
                    // IP-wide 120/minute bucket throttles normal UI use (and users behind NAT).
                    // Keep reads bounded per route, while preserving a shared write limit below.
                    "api:read:$path" to 300
                } else {
                    "api:write" to 120
                }
        }

    enum class BodyCheck { OK, TOO_LARGE, LENGTH_REQUIRED }

    fun checkBody(path: String, method: String, contentLength: String?, transferEncoding: String?): BodyCheck {
        if (method !in BODY_METHODS) return BodyCheck.OK
        // A chunked body has no declared size and would be buffered without a bound.
        if (transferEncoding != null) return BodyCheck.LENGTH_REQUIRED
        if (contentLength == null) return BodyCheck.OK
        val length = contentLength.toLongOrNull() ?: return BodyCheck.LENGTH_REQUIRED
        val limit = if (path == "/api/v1/admin/market-data/bist/replay") CSV_MAX_BODY_BYTES else DEFAULT_MAX_BODY_BYTES
        return if (length in 0..limit) BodyCheck.OK else BodyCheck.TOO_LARGE
    }
}
