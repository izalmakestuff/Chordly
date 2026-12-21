package com.music.chordly

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.music.chordly.auth.EncryptedPrefs
import kotlinx.coroutines.*
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import java.util.concurrent.TimeUnit

private val backupClient by lazy {
    OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .callTimeout(15, TimeUnit.SECONDS).build()
}

internal fun historyKey(account: String, profile: String?) = JSONArray().put(account).put(profile).toString()
internal var historyRevision by mutableIntStateOf(0)
    private set

@Composable
internal fun HistoryBackup(account: String?, profile: String?) {
    if (account.isNullOrBlank()) return
    val key = remember(account, profile) { historyKey(account, profile) }
    key(key) {
        var show by remember { mutableStateOf(false) }
        TextButton(onClick = { show = true }) { Text("Encrypted history backup") }
        if (show) {
            BackupDialog(key) { show = false }
        }
    }
}

@Composable
private fun BackupDialog(key: String, dismiss: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var code by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf("") }

    fun send(method: String) {
        pending = ""
        busy = true
        message = "Working…"
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val box = HistoryEnvelope(code)
                    val prefs = checkNotNull(EncryptedPrefs.openSecure(context, "chordly_recent"))
                    val request = Request.Builder().url("https://chordly.duckdns.org/api/v1/history")
                        .header("Authorization", "Bearer " + box.handle)
                    when (method) {
                        "DELETE" -> request.delete()
                        "PUT" -> {
                            val recent = prefs.getString(key, null) ?: error("Empty history")
                            request.put(box.seal(recent.toByteArray()).toRequestBody())
                        }
                        else -> request.get()
                    }
                    backupClient.newCall(request.build()).execute().use { response ->
                        check(response.code == if (method == "GET") 200 else 204)
                        if (method == "GET") {
                            val payload = response.peekBody(32769).bytes()
                            val restored = box.open(payload).decodeToString()
                            val rows = JSONArray(restored)
                            require(rows.length() <= 24)
                            repeat(rows.length()) {
                                val row = rows.getJSONObject(it)
                                require(row.getString("id").matches(Regex("[A-Za-z0-9_-]{11}")))
                                row.getString("title")
                                row.getString("artist")
                                require(row.optString("art").let { url -> url.isEmpty() || url.startsWith("https://") })
                            }
                            ensureActive()
                            check(prefs.edit().putString(key, restored).commit())
                        }
                    }
                }
                if (method == "GET") historyRevision++
                message = when (method) {
                    "GET" -> "History restored."
                    "PUT" -> "Encrypted backup saved. Keep your recovery key."
                    else -> "Server backup deleted."
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                message = "Couldn’t complete this request. Check your recovery key, listening history and server availability."
            } finally { busy = false }
        }
    }
    AlertDialog(
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        onDismissRequest = { if (!busy) dismiss() },
        title = { Text("Recently played") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Back up up to 24 tracks to Chordly. Generate a key once and save it privately before closing. Anyone with it can restore or delete this backup. No login details are sent.")
                OutlinedTextField(value = code, onValueChange = { code = it.trim().take(90); pending = "" },
                    label = { Text("Recovery key") }, enabled = !busy, maxLines = 4)
                if (code.isEmpty()) TextButton(onClick = { code = HistoryEnvelope.createCode() }) { Text("Generate key") }
                if (code.length == 86 && !busy) {
                    Row {
                        TextButton(onClick = { pending = "PUT" }) { Text("Save") }
                        TextButton(onClick = { pending = "GET" }) { Text("Restore") }
                        TextButton(onClick = { pending = "DELETE" }) { Text("Delete") }
                    }
                }
                Text(when (pending) {
                    "PUT" -> "Replace the backup for this key?"
                    "GET" -> "Replace local recent tracks for this profile?"
                    "DELETE" -> "Permanently delete this server backup?"
                    else -> message
                })
            }
        },
        confirmButton = { if (pending.isNotEmpty()) TextButton(onClick = { send(pending) }) { Text("Confirm") } },
        dismissButton = { TextButton(onClick = { dismiss() }, enabled = !busy) { Text("Close") } },
    )
}
