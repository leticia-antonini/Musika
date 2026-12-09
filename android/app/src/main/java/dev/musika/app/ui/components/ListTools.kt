package dev.musika.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import java.text.Normalizer
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A partir de quantos itens uma lista ganha a barra de pesquisa. */
const val SEARCH_MIN_ITEMS = 15

/** A partir de quantos itens uma lista ganha a barra de rolagem rápida. */
private const val FAST_SCROLL_MIN_ITEMS = 40

private val DIACRITICS = "\\p{Mn}+".toRegex()

/** Texto em minúsculas e sem acentos, para a busca ignorar "é"/"e" e maiúsculas. */
private fun String.searchKey(): String = Normalizer.normalize(this, Normalizer.Form.NFD).replace(DIACRITICS, "").lowercase()

/**
 * Chaves estáveis para listas que podem repetir o mesmo item (fila, playlist): o id seguido
 * de quantas vezes ele já apareceu. Mover ou remover um item mantém a chave dos outros, o
 * que deixa o `animateItem()` animar a mudança.
 */
fun <T> stableKeys(items: List<T>, id: (T) -> Any): List<String> {
    val seen = HashMap<Any, Int>()
    return items.map { item ->
        val key = id(item)
        val n = (seen[key] ?: 0) + 1
        seen[key] = n
        "$key#$n"
    }
}

/** Filtra [items] pelos textos que [fields] devolve; consulta vazia devolve a lista inteira. */
fun <T> List<T>.filterByQuery(query: String, fields: (T) -> List<String?>): List<T> {
    val q = query.trim().searchKey()
    if (q.isEmpty()) return this
    return filter { item -> fields(item).any { it != null && it.searchKey().contains(q) } }
}

private suspend fun <T> List<T>.filterByQueryOnDefault(
    query: String,
    fields: (T) -> List<String?>,
): List<T> {
    val normalizedQuery = query.trim().searchKey()
    if (normalizedQuery.isEmpty()) return this
    return withContext(Dispatchers.Default) {
        val context = currentCoroutineContext()
        buildList {
            for (item in this@filterByQueryOnDefault) {
                context.ensureActive()
                if (fields(item).any { it != null && it.searchKey().contains(normalizedQuery) }) add(item)
            }
        }
    }
}

/** Campo de pesquisa para filtrar a lista da tela (não vai ao servidor). */
@Composable
fun ListSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
) {
    PillSearchField(query, onQueryChange, placeholder, modifier.padding(horizontal = 16.dp, vertical = 8.dp))
}

/**
 * Campo de busca em formato de pílula, preenchido e sem contorno, usado na aba Buscar e nos
 * filtros das listas.
 */
@Composable
fun PillSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
) {
    val container = MaterialTheme.colorScheme.surfaceContainerHigh
    TextField(
        value = query,
        onValueChange = onQueryChange,
        placeholder = { Text(placeholder, maxLines = 1) },
        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton(onClick = { onQueryChange("") }) { Icon(Icons.Default.Close, contentDescription = "Limpar") }
            }
        },
        singleLine = true,
        shape = CircleShape,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = container,
            unfocusedContainerColor = container,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
        ),
        modifier = modifier.fillMaxWidth(),
    )
}

/**
 * Barra de rolagem rápida na lateral direita: aparece ao rolar e pode ser arrastada para
 * pular para qualquer ponto da lista. Use dentro do mesmo [Box] da lista.
 */
@Composable
fun BoxScope.FastScrollbar(state: LazyListState, contentPadding: PaddingValues = PaddingValues()) {
    FastScrollbarImpl(
        totalItems = { state.layoutInfo.totalItemsCount },
        visibleItems = { state.layoutInfo.visibleItemsInfo.size },
        firstVisible = { state.firstVisibleItemIndex },
        isScrolling = { state.isScrollInProgress },
        scrollToItem = { state.scrollToItem(it) },
        modifier = Modifier.align(Alignment.TopEnd).padding(bottom = contentPadding.calculateBottomPadding()),
    )
}

@Composable
fun BoxScope.FastScrollbar(state: LazyGridState, contentPadding: PaddingValues = PaddingValues()) {
    FastScrollbarImpl(
        totalItems = { state.layoutInfo.totalItemsCount },
        visibleItems = { state.layoutInfo.visibleItemsInfo.size },
        firstVisible = { state.firstVisibleItemIndex },
        isScrolling = { state.isScrollInProgress },
        scrollToItem = { state.scrollToItem(it) },
        modifier = Modifier.align(Alignment.TopEnd).padding(bottom = contentPadding.calculateBottomPadding()),
    )
}

@Composable
private fun FastScrollbarImpl(
    totalItems: () -> Int,
    visibleItems: () -> Int,
    firstVisible: () -> Int,
    isScrolling: () -> Boolean,
    scrollToItem: suspend (Int) -> Unit,
    modifier: Modifier,
) {
    // derivedStateOf: só recompõe quando o valor muda, não a cada frame de rolagem.
    val total by remember { derivedStateOf { totalItems() } }
    if (total < FAST_SCROLL_MIN_ITEMS) return

    val scope = rememberCoroutineScope()
    val scrolling by remember { derivedStateOf { isScrolling() } }
    var dragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(scrolling, dragging) {
        if (scrolling || dragging) {
            visible = true
        } else {
            delay(1500)
            visible = false
        }
    }
    val listFraction by remember {
        derivedStateOf {
            val maxFirst = (totalItems() - visibleItems()).coerceAtLeast(1)
            (firstVisible().toFloat() / maxFirst).coerceIn(0f, 1f)
        }
    }

    AnimatedVisibility(visible, modifier = modifier.fillMaxHeight(), enter = fadeIn(), exit = fadeOut()) {
        BoxWithConstraints(Modifier.fillMaxHeight().width(28.dp)) {
            val trackPx = constraints.maxHeight.toFloat()
            val thumbHeight = 56.dp
            val thumbPx = with(LocalDensity.current) { thumbHeight.toPx() }
            val range = (trackPx - thumbPx).coerceAtLeast(1f)

            fun jumpTo(y: Float) {
                dragFraction = ((y - thumbPx / 2) / range).coerceIn(0f, 1f)
                val maxFirst = (totalItems() - visibleItems()).coerceAtLeast(0)
                val target = (dragFraction * maxFirst).roundToInt()
                scope.launch { scrollToItem(target) }
            }

            Box(
                Modifier
                    .fillMaxSize()
                    .pointerInput(range) {
                        detectVerticalDragGestures(
                            onDragStart = {
                                dragging = true
                                jumpTo(it.y)
                            },
                            onDragEnd = { dragging = false },
                            onDragCancel = { dragging = false },
                        ) { change, _ ->
                            change.consume()
                            jumpTo(change.position.y)
                        }
                    },
            ) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .offset {
                            val f = if (dragging) dragFraction else listFraction
                            IntOffset(0, (f * range).roundToInt())
                        }
                        .padding(end = 4.dp)
                        .size(width = if (dragging) 8.dp else 6.dp, height = thumbHeight)
                        .background(
                            if (dragging) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                            RoundedCornerShape(50),
                        ),
                )
            }
        }
    }
}

/**
 * Lista com barra de pesquisa no topo (só quando tem [SEARCH_MIN_ITEMS] ou mais itens).
 * [content] recebe os itens filtrados dentro de um [Box], onde cabe a [FastScrollbar].
 */
@Composable
fun <T> SearchableList(
    items: List<T>,
    placeholder: String,
    fields: (T) -> List<String?>,
    content: @Composable BoxScope.(filtered: List<T>) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var filtered by remember(items) { mutableStateOf(items) }
    var filteredQuery by remember(items) { mutableStateOf("") }
    val isFiltering = query != filteredQuery
    LaunchedEffect(items, query) {
        filtered = items.filterByQueryOnDefault(query, fields)
        filteredQuery = query
    }
    Column(Modifier.fillMaxSize()) {
        if (items.size >= SEARCH_MIN_ITEMS) ListSearchField(query, { query = it }, placeholder)
        Box(Modifier.fillMaxWidth().weight(1f)) {
            when {
                isFiltering -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularWavyProgressIndicator() }
                filtered.isEmpty() -> EmptyState("Nada encontrado para \"${query.trim()}\".")
                else -> content(filtered)
            }
        }
    }
}
