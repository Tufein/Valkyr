package com.tufein.valkyr.util

/**
 * 10.4: an SFTP server, written in the same "server" field the WebDAV address uses:
 * `sftp://host[:port]/path`. The user name and password go in their own fields (a `user@` in the address is refused,
 * like everywhere else), the folder is the app's folder inside that path. The host's key is pinned the first time the
 * connection is tested (see [com.tufein.valkyr.data.service.SftpFs]). Pure JVM.
 */
data class SftpTarget(val host: String, val port: Int, val baseUrl: String) {
    companion object {
        const val DEFAULT_PORT = 22

        fun isSftp(server: String): Boolean = server.trim().startsWith("sftp://", ignoreCase = true)

        /** The target [server] names, or null when it is not an sftp address or has no host. */
        fun parse(server: String): SftpTarget? {
            val text = server.trim()
            if (!isSftp(text) || text.any { it.isWhitespace() && it != ' ' }) return null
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
            // Typed or already encoded: every segment is decoded and encoded once, so both forms give the same address.
            val segments = rest.substringAfter('/', "").split('/').filter { it.isNotEmpty() }.map { WebDavPaths.percentDecode(it) }
            if (segments.any { it == "." || it == ".." }) return null
            val base = WebDavPaths.join("sftp://$authority/", segments, asCollection = true)
            return SftpTarget(host, portNumber, base)
        }
    }
}
