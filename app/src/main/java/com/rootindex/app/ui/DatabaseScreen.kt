package com.rootindex.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.rootindex.app.data.model.ModelRef
import com.rootindex.app.data.remote.ReportRepository
import kotlinx.coroutines.CancellationException

private sealed interface Page {
    data object Brands : Page
    data class Models(val brand: String) : Page
    data class Detail(val brand: String, val model: ModelRef) : Page
}

private sealed interface Load<out V> {
    data object Loading : Load<Nothing>
    data class Ok<V>(val value: V) : Load<V>
    data class Err(val message: String) : Load<Nothing>
}

@Composable
private fun <V> rememberLoad(page: Page, attempt: Int, block: suspend () -> V): State<Load<V>> =
    produceState<Load<V>>(Load.Loading, page, attempt) {
        value = Load.Loading
        value = try {
            Load.Ok(block())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Load.Err(e.message ?: "Could not reach the database")
        }
    }

@Composable
private fun <V> LoadView(load: Load<V>, empty: String, onRetry: () -> Unit, content: @Composable (V) -> Unit) {
    when (load) {
        Load.Loading -> Text("Loading...", style = T.small)
        is Load.Err -> {
            Text("Database error: ${load.message}", style = T.small.copy(color = C.bad))
            GhostButton("Retry", onClick = onRetry)
        }
        is Load.Ok -> {
            val v = load.value
            if (v is Collection<*> && v.isEmpty()) Text(empty, style = T.small) else content(v)
        }
    }
}

@Composable
private fun Header(title: String, subtitle: String, onBack: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(48.dp).clip(CircleShape).clickable(onClickLabel = "Back", onClick = onBack),
            contentAlignment = Alignment.Center
        ) { Ico(I.Back, C.text, 26.dp) }
        Spacer(Modifier.width(8.dp))
        Column { ScreenTitle(title, subtitle) }
    }
}

@Composable
private fun ListRow(icon: ImageVector, title: String, sub: String, onClick: () -> Unit) {
    Panel {
        Row(
            Modifier.clickable(onClick = onClick).padding(18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconBadge(icon)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = T.h2)
                Text(sub, style = T.small)
            }
            Ico(I.Chevron, C.muted, 22.dp)
        }
    }
}

@Composable
fun DatabaseScreen() {
    val repo = remember { ReportRepository() }
    var page by remember { mutableStateOf<Page>(Page.Brands) }
    var attempt by remember { mutableIntStateOf(0) }

    BackHandler(enabled = page !is Page.Brands) {
        val p = page
        page = if (p is Page.Detail) Page.Models(p.brand) else Page.Brands
    }

    // A new page starts scrolled to the top.
    val scroll = key(page) { rememberScrollState() }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        when (val p = page) {
            Page.Brands -> {
                ScreenTitle("Database", "Phones reported by the community")
                val load by rememberLoad(p, attempt) { repo.brands() }
                LoadView(load, "No reports yet. Share a result from the Home tab to add the first phone.", { attempt++ }) { list ->
                    list.forEach { (name, count) ->
                        ListRow(I.Database, name, if (count == 1) "1 model" else "$count models") { page = Page.Models(name) }
                    }
                }
            }
            is Page.Models -> {
                Header(p.brand, "Models") { page = Page.Brands }
                val load by rememberLoad(p, attempt) { repo.models(p.brand) }
                LoadView(load, "No models yet.", { attempt++ }) { list ->
                    list.forEach { m -> ListRow(I.Phone, m.name, m.codename) { page = Page.Detail(p.brand, m) } }
                }
            }
            is Page.Detail -> {
                Header("${p.brand} ${p.model.name}", p.model.codename) { page = Page.Models(p.brand) }
                val load by rememberLoad(p, attempt) { repo.modelBuckets(p.brand, p.model.codename, p.model.name) }
                LoadView(load, "No reports yet.", { attempt++ }) { buckets -> ModelPanels(buckets, null) }
            }
        }
    }
}
