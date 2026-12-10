package dev.musika.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.musika.data.api.Track

/** "Tocar" largo + aleatório (e botões extras) no topo de álbum, artista, playlist… */
@Composable
fun PlayButtons(tracks: List<Track>, modifier: Modifier = Modifier, extra: @Composable RowScope.() -> Unit = {}) {
    val actions = LocalTrackActions.current
    Row(
        modifier.padding(horizontal = 20.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Button(
            onClick = { actions.play(tracks) },
            enabled = tracks.isNotEmpty(),
            shapes = ButtonDefaults.shapes(),
            contentPadding = ButtonDefaults.contentPaddingFor(ButtonDefaults.MediumContainerHeight),
            modifier = Modifier.weight(1f).height(ButtonDefaults.MediumContainerHeight),
        ) {
            Icon(Icons.Rounded.PlayArrow, null, Modifier.size(ButtonDefaults.iconSizeFor(ButtonDefaults.MediumContainerHeight)))
            Spacer(Modifier.width(8.dp))
            Text("Tocar", style = ButtonDefaults.textStyleFor(ButtonDefaults.MediumContainerHeight))
        }
        FilledTonalIconButton(
            onClick = { actions.shuffle(tracks) },
            enabled = tracks.isNotEmpty(),
            shapes = IconButtonDefaults.shapes(),
            modifier = Modifier.size(ButtonDefaults.MediumContainerHeight),
        ) { Icon(Icons.Rounded.Shuffle, "Aleatório") }
        extra()
    }
}
