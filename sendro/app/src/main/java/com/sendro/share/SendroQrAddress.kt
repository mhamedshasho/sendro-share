package com.sendro.share

import java.net.URI

/**
 * Parses the deliberately small QR format used by SENDRO.
 * Only RFC1918/private or IPv4 link-local destinations are accepted.
 * This is input validation, not peer authentication.
 */
internal object SendroQrAddress {
    private const val EXPECTED_PORT = 43821

    fun parse(raw: String): String? {
        val uri = try { URI(raw) } catch (_: Exception) { return null }
        if (uri.scheme != "sendro" || uri.host != "connect") return null
        if (uri.rawPath.orEmpty().isNotEmpty() || uri.rawFragment != null || uri.rawUserInfo != null || uri.port != -1) return null

        val values = linkedMapOf<String, String>()
        val query = uri.rawQuery ?: return null
        for (part in query.split("&")) {
            val split = part.split("=", limit = 2)
            if (split.size != 2 || split[0] !in setOf("host", "port") || values.put(split[0], split[1]) != null) {
                return null
            }
        }
        if (values.keys != setOf("host", "port") || values["port"] != EXPECTED_PORT.toString()) return null

        val host = values["host"] ?: return null
        val octets = host.split(".")
        if (octets.size != 4) return null
        val numbers = octets.map { part ->
            if (part.isEmpty() || part.any { it !in '0'..'9' } ||
                (part.length > 1 && part.startsWith("0"))) return null
            part.toIntOrNull()?.takeIf { it in 0..255 } ?: return null
        }
        val a = numbers[0]
        val b = numbers[1]
        val isPrivate = a == 10 ||
            (a == 172 && b in 16..31) ||
            (a == 192 && b == 168) ||
            (a == 169 && b == 254)
        return host.takeIf { isPrivate }
    }
}
