package com.tufein.valkyr.util

/**
 * 10.9: a private key for SFTP login (11.0: with its passphrase when it has one), kept in the cloud's password slot (it never leaves the device and is not in a
 * backup file, like the password). A key is recognised by its `-----BEGIN ... PRIVATE KEY-----` line. Text pasted into
 * a single-line field comes back with spaces instead of line breaks; [normalize] puts the lines back. Pure JVM.
 */
object SftpKey {
    /** A key file is a few kilobytes; anything bigger is not one. */
    const val MAX_BYTES = 16 * 1024

    private val HEADER = Regex("""-----BEGIN ([A-Z0-9 ]*PRIVATE KEY)-----""")

    /** Whether [secret] (the saved password) holds a private key instead of a password. */
    fun isKey(secret: String): Boolean = HEADER.containsMatchIn(secret.trimStart().take(80))

    /** The key as JSch reads it (one block, 64-character lines, ending in a line break), or null when it is not a key. */
    fun normalize(text: String): ByteArray? {
        val clean = text.trim().replace("\r\n", "\n").replace('\r', '\n')
        val header = HEADER.find(clean) ?: return null
        if (header.range.first != 0) return null
        val kind = header.groupValues[1]
        val footer = "-----END $kind-----"
        val end = clean.indexOf(footer)
        if (end < 0) return null
        val body = clean.substring(header.range.last + 1, end)
        // Old PEM keys may carry headers ("Proc-Type: 4,ENCRYPTED"); they stay on their own lines.
        val lines = if ('\n' in body.trim()) body.trim().lines().map { it.trim() } else splitSingleLine(body)
        if (lines.isEmpty()) return null
        return buildString {
            append("-----BEGIN ").append(kind).append("-----\n")
            lines.forEach { append(it).append('\n') }
            append(footer).append('\n')
        }.toByteArray(Charsets.UTF_8)
    }

    /** A key that was flattened onto one line: headers such as `Proc-Type: 4,ENCRYPTED DEK-Info: AES-128-CBC,AB12` first, then base64. */
    private fun splitSingleLine(body: String): List<String> {
        val words = body.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()
        val lines = mutableListOf<String>()
        var i = 0
        while (i < words.size && words[i].endsWith(":")) {
            lines += words[i] + " " + words.getOrElse(i + 1) { "" }
            i += 2
        }
        // The empty line between the headers and the data is part of the format.
        if (i > 0) lines += ""
        lines += words.drop(i).joinToString("").chunked(64)
        return lines
    }

    /** Whether the key is protected by a passphrase, for the PEM forms that say so in the text. */
    fun looksEncrypted(secret: String): Boolean = "ENCRYPTED" in secret.take(400)

    /** 11.0: a key's passphrase is saved after the key's last line, on a line of its own. */
    private const val PASS_LINE = "Valkyr-Passphrase: "

    /** The saved secret split into the key text and its passphrase (null when none was saved). */
    fun split(secret: String): Pair<String, String?> {
        val at = secret.lastIndexOf("\n" + PASS_LINE)
        if (at < 0) return secret to null
        return secret.substring(0, at + 1) to secret.substring(at + 1 + PASS_LINE.length).trim('\n', '\r').ifEmpty { null }
    }

    /** [key] (as [normalize] gives it) with [passphrase] saved beside it. */
    fun withPassphrase(key: String, passphrase: String): String = key.trimEnd('\n') + "\n" + PASS_LINE + passphrase.replace("\n", "").replace("\r", "") + "\n"

    /** Whether the key needs a passphrase to be used, read from the key itself (also for the OpenSSH format). */
    fun isEncrypted(key: ByteArray): Boolean = try {
        com.jcraft.jsch.KeyPair.load(com.jcraft.jsch.JSch(), key, null).isEncrypted
    } catch (e: Exception) { looksEncrypted(String(key, Charsets.UTF_8)) }

    /** Whether [passphrase] opens the encrypted [key]. */
    fun unlocks(key: ByteArray, passphrase: String): Boolean = try {
        com.jcraft.jsch.KeyPair.load(com.jcraft.jsch.JSch(), key, null).decrypt(passphrase)
    } catch (e: Exception) { false }
}
