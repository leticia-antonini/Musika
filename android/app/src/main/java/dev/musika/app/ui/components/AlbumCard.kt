package dev.musika.app.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.background
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Composable
fun CoverCard(
    title: String,
    subtitle: String,
    coverId: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    /** Largura fixa (carrosséis). Nulo = ocupa a largura da célula do grid, com capa quadrada. */
    size: Dp? = 148.dp,
    /** Chave do shared element da capa (ver [CoverTransition]). */
    sharedKey: String? = null,
) {
    Column(
        modifier
            .then(if (size != null) Modifier.width(size) else Modifier.fillMaxWidth())
            .clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .clickable(onClick = onClick)
            .padding(8.dp),
    ) {
        CoverImage(
            coverId,
            size?.minus(16.dp),
            Modifier.sharedCover(sharedKey),
            corner = 20.dp,
        )
        Spacer(Modifier.height(6.dp))
        Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
