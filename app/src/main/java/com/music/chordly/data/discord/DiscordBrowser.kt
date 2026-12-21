package com.music.chordly.data.discord

import android.content.Context
import android.net.Uri
import androidx.browser.customtabs.CustomTabsClient
import androidx.browser.customtabs.CustomTabsIntent

/** Pin the authorization page to a browser, but allow the return link to open Chordly. */
internal fun openDiscordBrowser(context: Context, url: String): Boolean {
    if (url != SocialPresence.browserUrl.value) return false
    return runCatching {
        val provider = CustomTabsClient.getPackageName(context, null) ?: return false
        val tab = CustomTabsIntent.Builder()
            .setBookmarksButtonEnabled(false)
            .setDownloadButtonEnabled(false)
            .setShareState(CustomTabsIntent.SHARE_STATE_OFF)
            .setSendToExternalDefaultHandlerEnabled(true)
            .build()
        tab.intent.setPackage(provider)
        tab.launchUrl(context, Uri.parse(url))
        true
    }.getOrDefault(false)
}
