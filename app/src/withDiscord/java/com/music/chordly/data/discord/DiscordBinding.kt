package com.music.chordly.data.discord

internal fun bindDiscord(activity: android.app.Activity): Boolean {
    System.loadLibrary("discord_partner_sdk")
    com.discord.socialsdk.DiscordSocialSdkInit.setEngineActivity(activity)
    System.loadLibrary("chordly_presence")
    return true
}
