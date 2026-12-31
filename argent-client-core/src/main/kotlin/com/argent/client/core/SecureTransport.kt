package com.argent.client.core

import io.ktor.client.plugins.api.createClientPlugin

/** Plain HTTP/WS is acceptable only for a gateway on this machine or the local network (development). */
internal fun isTransportAllowed(scheme: String, host: String): Boolean =
    when (scheme.lowercase()) {
        "https", "wss" -> true
        "http", "ws" -> isLocalHost(host)
        else -> false
    }

private fun isLocalHost(host: String): Boolean {
    val name = host.removePrefix("[").removeSuffix("]").lowercase()
    if (name == "localhost" || name == "::1" || name.endsWith(".local")) return true
    val parts = name.split('.')
    val octets = parts.mapNotNull { part -> part.toIntOrNull()?.takeIf { it in 0..255 } }
    // Only a literal IPv4 address counts; "10.example.com" is a public name.
    if (parts.size != 4 || octets.size != 4) return false
    return octets[0] == 127 || octets[0] == 10 ||
        (octets[0] == 192 && octets[1] == 168) ||
        (octets[0] == 172 && octets[1] in 16..31)
}

/** Stops passwords and tokens from leaving the device unencrypted, on both Android and the terminal. */
internal val SecureTransport =
    createClientPlugin("SecureTransport") {
        onRequest { request, _ ->
            check(isTransportAllowed(request.url.protocol.name, request.url.host)) {
                "Güvensiz bağlantı engellendi: https:// kullanın. / Insecure connection blocked: use https://."
            }
        }
    }
