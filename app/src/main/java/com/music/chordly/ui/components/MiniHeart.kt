package com.music.chordly.ui.components

import androidx.compose.foundation.layout.size
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.music.chordly.R
import com.music.chordly.ui.icons.ChordlyIcons

@Composable
internal fun MiniHeart(liked: Boolean, onLike: () -> Unit, width: Int) {
    IconButton(onClick = onLike, modifier = Modifier.size(width.dp)) {
        Icon(
            if (liked) ChordlyIcons.HeartFilled else ChordlyIcons.Heart,
            stringResource(if (liked) R.string.remove_from_liked else R.string.like),
            tint = if (liked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(if (width < 40) 17.dp else 21.dp),
        )
    }
}
