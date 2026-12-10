package dev.musika.ui.folder

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.musika.AppContainer
import dev.musika.data.api.FolderListing
import dev.musika.data.api.FolderRef
import dev.musika.ui.common.Load
import dev.musika.ui.common.LoadViewModel
import dev.musika.ui.components.ErrorState
import dev.musika.ui.components.ListPage
import dev.musika.ui.components.LoadingState
import dev.musika.ui.components.PlayButtons
import dev.musika.ui.components.TrackActions
import dev.musika.ui.components.TrackRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Box

class FolderViewModel(private val app: AppContainer, val path: String) : LoadViewModel<FolderListing>() {
    init {
        start()
    }

    override suspend fun load() = app.api.folder(path)
}

@Composable
fun FolderScreen(vm: FolderViewModel, open: (String) -> Unit, favorites: Set<Long>, playingId: Long?, actions: TrackActions) {
    val name = vm.path.substringAfterLast('/').ifEmpty { "Pastas" }
    val parent = vm.path.substringBeforeLast('/', "").takeIf { vm.path.contains('/') }
    ListPage(name, subtitle = parent, refreshing = vm.refreshing, onRefresh = vm::refresh) {
        folderItems(vm.state, vm::retry, open, favorites, playingId, actions)
    }
}

/** Conteúdo de uma pasta (também usado na aba Pastas da biblioteca). */
fun LazyListScope.folderItems(
    state: Load<FolderListing>,
    retry: () -> Unit,
    open: (String) -> Unit,
    favorites: Set<Long>,
    playingId: Long?,
    actions: TrackActions,
) {
    when (state) {
        Load.Loading -> item { Box(Modifier.fillParentMaxHeight(0.6f)) { LoadingState() } }
        is Load.Error -> item { Box(Modifier.fillParentMaxHeight(0.6f)) { ErrorState(state.message, retry) } }
        is Load.Ready -> {
            val listing = state.value
            if (listing.tracks.isNotEmpty()) item { PlayButtons(listing.tracks) }
            items(listing.folders, key = { "d:" + it.path }) { FolderRow(it) { open(it.path) } }
            itemsIndexed(listing.tracks, key = { _, t -> "t:" + t.id }) { i, t ->
                TrackRow(t, { actions.play(listing.tracks, i) }, playing = t.id == playingId, favorite = t.id in favorites)
            }
        }
    }
}

@Composable
private fun FolderRow(folder: FolderRef, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(color = MaterialTheme.colorScheme.tertiaryContainer, shape = RoundedCornerShape(14.dp), modifier = Modifier.size(56.dp)) {
            Box(contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Folder, null, tint = MaterialTheme.colorScheme.onTertiaryContainer) }
        }
        Spacer(Modifier.width(16.dp))
        Text(folder.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
