package com.music.chordly

import android.app.NotificationManager
import android.content.Intent
import android.content.SharedPreferences
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import org.json.JSONArray

@Composable
internal fun ListenerInbox(onUpdate: () -> Unit) {
    val visible by ListenerAlerts.open.collectAsState()
    if (!visible) return
    val c = LocalContext.current
    val prefs = ListenerAlerts.prefs(c)
    val db = ListenerAlerts.store(c)
    var items by remember(db) { mutableStateOf(db.getString("items", "[]")) }
    DisposableEffect(db) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> items = db.getString("items", "[]") }
        db.registerOnSharedPreferenceChangeListener(listener)
        onDispose { db.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val available by com.music.chordly.data.AppUpdateChecker.available.collectAsState()
    val close = { ListenerAlerts.open.value = false }
    AlertDialog(onDismissRequest = close, title = { Text("Notifications") },
        confirmButton = { TextButton(onClick = close) { Text("Done") } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Choose what appears here and in Android. Checks run periodically when online.")
                ListenerAlerts.kinds.forEach { (kind, name) ->
                    var enabled by remember { mutableStateOf(prefs.getBoolean(kind, false)) }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(name, Modifier.weight(1f))
                        Switch(checked = enabled, onCheckedChange = {
                            enabled = it
                            prefs.edit().putBoolean(kind, it).apply()
                            if (!it) c.getSystemService(NotificationManager::class.java)?.cancel("listener-$kind", 1)
                            ListenerAlerts.schedule(c, now = true)
                        })
                    }
                }
                Text("Picks use your YouTube Music history. Artist alerts start after the first check.", style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = {
                    c.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, c.packageName))
                }) { Text("Android notification settings") }
                available?.let { update ->
                    TextButton(onClick = { close(); onUpdate() }) { Text("Review Chordly " + update.version) }
                }
                HorizontalDivider()
                val messages = remember(items) { JSONArray(items) }
                if (messages.length() == 0) Text("Your inbox is empty", Modifier.padding(vertical = 16.dp))
                else TextButton(onClick = { db.edit().remove("items").apply() }) { Text("Clear inbox") }
                for (i in messages.length() - 1 downTo 0) {
                    val entry = messages.getJSONObject(i)
                    val path = entry.optString("path")
                    Column(Modifier.fillMaxWidth().clickable(enabled = path.isNotEmpty()) {
                        close()
                        c.startActivity(ListenerAlerts.intent(c, path))
                    }.padding(vertical = 10.dp)) {
                        Text(entry.getString("title"), style = MaterialTheme.typography.titleSmall)
                        Text(entry.getString("body"))
                    }
                }
            }
        })
}
