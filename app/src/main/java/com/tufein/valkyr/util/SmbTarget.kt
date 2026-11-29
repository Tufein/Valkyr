package com.tufein.valkyr.util

/**
 * 10.5: a Windows / Samba / NAS share, written in the same "server" field the WebDAV address uses:
 * `smb://host[:port]/share[/folder]`. The user name and password are the login (`DOMAIN\user` names a domain), the
 * folder is the app's folder inside that path. Pure JVM.
 */
data class SmbTarget(val host: String, val port: Int, val share: String, val baseUrl: String) {
    companion object {
        const val DEFAULT_PORT = 445

        fun isSmb(server: String): Boolean = server.trim().startsWith("smb://", ignoreCase = true)

        /** The target [server] names, or null when it is not an smb address, or has no host or share. */
        fun parse(server: String): SmbTarget? {
            val text = server.trim()
            if (!isSmb(text) || text.any { it.isWhitespace() && it != ' ' }) return null
            val rest = text.substringAfter("://").substringBefore('#').substringBefore('?')
            val authority = rest.substringBefore('/').lowercase()
            if (authority.isEmpty() || authority.contains('@') || authority.startsWith(':') || authority.contains(' ')) return null
            val (host, port) = if (authority.startsWith("[")) {
                val close = authority.indexOf(']')
                if (close < 0) return null
                authority.substring(1, close) to authority.substring(close + 1).removePrefix(":").ifEmpty { null }
            } else authority.substringBefore(':') to authority.substringAfter(':', "").ifEmpty { null }
            if (host.isEmpty()) return null
            val portNumber = if (port == null) DEFAULT_PORT else port.toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
            val segments = rest.substringAfter('/', "").split('/').filter { it.isNotEmpty() }.map { WebDavPaths.percentDecode(it) }
            if (segments.isEmpty() || segments.any { it == "." || it == ".." || it.contains('\\') }) return null
            val base = WebDavPaths.join("smb://$authority/", segments, asCollection = true)
            return SmbTarget(host, portNumber, segments.first(), base)
        }
    }
}
