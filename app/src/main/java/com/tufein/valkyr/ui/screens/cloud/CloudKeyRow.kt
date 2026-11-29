package com.tufein.valkyr.ui.screens.cloud

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.tufein.valkyr.R
import com.tufein.valkyr.ui.components.ActionPill
import com.tufein.valkyr.ui.components.DialogButton
import com.tufein.valkyr.ui.components.closeOnGamepadB
import com.tufein.valkyr.ui.components.rememberInitialFocus
import com.tufein.valkyr.util.SftpKey

/**
 * 10.9: "Private key" for an SFTP server: picks a key file (OpenSSH or PEM) and hands its text to [onKey], which saves it
 * in the password slot. 11.0: a key with a passphrase asks for it once and is saved together with it. Choosing a file
 * again replaces the key; typing a password replaces it too.
 */
@Composable
internal fun SftpKeyRow(usesKey: Boolean, onKey: (String) -> Unit) {
    val context = LocalContext.current
    var locked by remember { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val text = readKeyFile(context, uri)
            when {
                text == null -> Toast.makeText(context, R.string.v109_key_bad_file, Toast.LENGTH_LONG).show()
                SftpKey.isEncrypted(text.toByteArray(Charsets.UTF_8)) -> locked = text
                else -> onKey(text)
            }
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
    locked?.let { key ->
        KeyPassphraseDialog(key, onSave = { onKey(SftpKey.withPassphrase(key, it)) }, onDismiss = { locked = null })
    }
}

/** Asks for the passphrase of [key]; it is only accepted when it really opens the key. */
@Composable
private fun KeyPassphraseDialog(key: String, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var pass by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }
    val focus = rememberInitialFocus()
    AlertDialog(
        modifier = Modifier.closeOnGamepadB(onDismiss),
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.v110_pass_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.v110_pass_message), style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(
                    value = pass,
                    onValueChange = { pass = it; wrong = false },
                    label = { Text(stringResource(R.string.v110_pass_label)) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus)
                )
                if (wrong) Text(stringResource(R.string.v110_pass_wrong), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            DialogButton(
                text = stringResource(R.string.dialog_save),
                enabled = pass.isNotEmpty(),
                onClick = {
                    if (SftpKey.unlocks(key.toByteArray(Charsets.UTF_8), pass)) { onSave(pass); onDismiss() } else wrong = true
                }
            )
        },
        dismissButton = { DialogButton(text = stringResource(R.string.dialog_cancel), onClick = onDismiss) }
    )
}

/** The key file's text (normalised), or null when it is too big, unreadable or not a private key. */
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
        SftpKey.normalize(String(out.toByteArray(), Charsets.UTF_8))?.let { String(it, Charsets.UTF_8) }
    }
}.getOrNull()
