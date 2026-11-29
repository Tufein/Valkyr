package com.tufein.valkyr.ui.screens.cloud

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.tufein.valkyr.R
import com.tufein.valkyr.ui.components.ActionPill
import com.tufein.valkyr.util.SftpKey

/**
 * 10.9: "Private key" for an SFTP server: picks a key file (OpenSSH or PEM, without passphrase) and hands its text to
 * [onKey], which saves it in the password slot. Choosing again replaces it; changing the password (a password is typed) replaces it too.
 */
@Composable
internal fun SftpKeyRow(usesKey: Boolean, onKey: (String) -> Unit) {
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val text = readKeyFile(context, uri)
            if (text != null) onKey(text) else Toast.makeText(context, R.string.v109_key_bad_file, Toast.LENGTH_LONG).show()
        }
    }
    val open = { picker.launch(arrayOf("*/*")) }
    DavRow(
        icon = R.drawable.ic_key,
        title = stringResource(R.string.v109_key_title),
        about = stringResource(R.string.v109_key_about),
        hint = stringResource(if (usesKey) R.string.v109_key_in_use else R.string.v109_key_none),
        onClick = open
    ) { ActionPill(stringResource(R.string.v109_key_choose), open) }
}

/** The key file's text, or null when it is too big, unreadable, passphrase-protected or not a private key. */
internal fun readKeyFile(context: Context, uri: Uri): String? = runCatching {
    context.contentResolver.openInputStream(uri)?.use { input ->
        // Reads at most MAX_BYTES (InputStream.readNBytes needs API 33; the app supports 29).
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(4096)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            if (out.size() + n > SftpKey.MAX_BYTES) return@use null
            out.write(buffer, 0, n)
        }
        val text = String(out.toByteArray(), Charsets.UTF_8)
        SftpKey.normalize(text)?.let { String(it, Charsets.UTF_8) }?.takeIf { !SftpKey.looksEncrypted(it) }
    }
}.getOrNull()
