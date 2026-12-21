// Adapted under GPL-3.0. See licenses/ATTRIBUTION.txt for original authors and sources.
// Modified for Chordly, 2026-12-20. See licenses/ATTRIBUTION.txt.
package com.music.chordly.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.music.chordly.ui.components.PAGE_GUTTER
import com.music.chordly.sharedui.resources.*
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun ChordlyMoodCard(
    title: String,
    artworkUrl: String?,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val gradient = remember(title) {
        val hash = title.hashCode()
        val start = Color.hsv((hash and 255) / 255f * 360f, .76f, .60f)
        val end = Color.hsv(((hash shr 8) and 255) / 255f * 360f, .70f, .87f)
        Brush.linearGradient(listOf(start, end))
    }
    Box(
        modifier.aspectRatio(2f).clip(RoundedCornerShape(10.dp))
            .background(gradient).clickable(onClick = onClick),
    ) {
        Icon(
            painterResource(Res.drawable.ic_logo), contentDescription = null,
            tint = Color.White,
            modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).size(15.dp),
        )
        if (artworkUrl != null) {
            AsyncImage(
                model = artworkUrl, contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.align(Alignment.BottomEnd).offset(8.dp, 12.dp)
                    .size(64.dp).rotate(25f).clip(RoundedCornerShape(6.dp)),
            )
        }
        Text(
            title, style = MaterialTheme.typography.titleSmall, color = Color.White,
            maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 12.dp, top = 12.dp, end = if (artworkUrl == null) 30.dp else 65.dp),
        )
    }
}

@Composable
internal fun SearchMoods(onSearch: (String) -> Unit) {
    val moods = listOf(
        Res.string.mood_commuting, Res.string.mood_party,
        Res.string.mood_energy, Res.string.mood_fitness,
        Res.string.mood_chill, Res.string.mood_focus,
        Res.string.mood_gaming, Res.string.mood_relax,
    )
    Column(Modifier.fillMaxWidth().padding(PAGE_GUTTER), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(stringResource(Res.string.find_your_mood), style = MaterialTheme.typography.titleLarge)
        for (pair in moods.chunked(2)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                for (label in pair) {
                    val title = stringResource(label)
                    ChordlyMoodCard(title, null, Modifier.weight(1f)) { onSearch("$title music") }
                }
            }
        }
    }
}
