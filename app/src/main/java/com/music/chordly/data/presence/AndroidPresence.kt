package com.music.chordly.data.presence

import android.app.Application
import android.content.Context
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

/** Only count opted-in, foreground sessions. No account or track identifiers. */
object AndroidPresence {
    private val optedIn = MutableStateFlow(false)
    val enabled = optedIn.asStateFlow()
    private val presence by lazy { Presence(PresencePlatform.Android, UUID.randomUUID().toString()) }
    private var foreground = false
    private lateinit var prefs: android.content.SharedPreferences

    fun install(app: Application) {
        prefs = app.getSharedPreferences("chordly_presence", Context.MODE_PRIVATE)
        optedIn.value = prefs.getBoolean("enabled", false)
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                foreground = true
                if (optedIn.value) presence.setOpen(true)
            }
            override fun onStop(owner: LifecycleOwner) {
                foreground = false
                if (optedIn.value) presence.setOpen(false)
            }
        })
    }

    fun setEnabled(value: Boolean) {
        prefs.edit().putBoolean("enabled", value).apply()
        optedIn.value = value
        presence.setOpen(foreground && value)
    }
}
