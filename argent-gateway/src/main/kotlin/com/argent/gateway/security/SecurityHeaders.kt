package com.argent.gateway.security

import io.ktor.server.application.createApplicationPlugin
import io.ktor.server.request.path

class SecurityHeadersConfig {
    /** Only meaningful behind HTTPS, so it stays off for local development. */
    var hsts: Boolean = false
}

val SecurityHeaders =
    createApplicationPlugin("SecurityHeaders", ::SecurityHeadersConfig) {
        val hsts = pluginConfig.hsts
        onCall { call ->
            val headers = call.response.headers
            headers.append("X-Content-Type-Options", "nosniff")
            headers.append("X-Frame-Options", "DENY")
            // Account pages carry one-time tokens in the query string; never leak them as a referrer.
            headers.append("Referrer-Policy", "no-referrer")
            headers.append("Cache-Control", "no-store")
            val path = RequestPolicy.normalizePath(call.request.path())
            // The account pages use one small inline script; everything else needs no active content.
            val script = if (path.startsWith("/account")) "script-src 'unsafe-inline'; " else ""
            headers.append(
                "Content-Security-Policy",
                "default-src 'none'; ${script}form-action 'self'; frame-ancestors 'none'; base-uri 'none'",
            )
            if (hsts) headers.append("Strict-Transport-Security", "max-age=31536000; includeSubDomains")
        }
    }
