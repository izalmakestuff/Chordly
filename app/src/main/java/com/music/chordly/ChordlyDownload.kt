package com.music.chordly

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.shape.CircleShape
import com.music.chordly.ui.components.chordlySurface
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.chordly.data.model.Song
import com.music.chordly.download.DownloadState
import com.music.chordly.download.Downloads
import com.music.chordly.ui.icons.ChordlyIcons

@Composable
internal fun ChordlyDownload(song: Song, start: () -> Unit) {
    val active by Downloads.active.collectAsStateWithLifecycle()
    val saved by Downloads.saved.collectAsStateWithLifecycle()
    val stored = song.videoId in saved || song.localUri != null
    val state = active[song.videoId]
    val busy = state is DownloadState.Running || state is DownloadState.Queued
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(34.dp)
            .clip(CircleShape)
            .chordlySurface(CircleShape, Color.Transparent, lens = false, selected = stored)
            .clickable(enabled = !stored && !busy, role = Role.Button, onClick = start),
    ) {
        if (busy) {
            CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
        } else {
            Icon(
                if (stored) ChordlyIcons.Check else ChordlyIcons.Download,
                stringResource(if (stored) R.string.downloaded else R.string.download),
                tint = if (stored) Color(0xFF9AE7B1) else Color.White,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}
