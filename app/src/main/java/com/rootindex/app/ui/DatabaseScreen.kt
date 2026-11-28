package com.rootindex.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.rootindex.app.R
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
private fun <V> rememberLoad(key: Any, block: suspend () -> V): State<Load<V>> =
    produceState<Load<V>>(Load.Loading, key) {
        value = try {
            Load.Ok(block())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Load.Err(e.message ?: "Could not reach the database")
        }
    }

@Composable
private fun <V> LoadView(load: Load<V>, empty: String, content: @Composable (V) -> Unit) {
    when (load) {
        Load.Loading -> Text("Loading...", style = T.small)
        is Load.Err -> Text("Database error: ${load.message}", style = T.small.copy(color = C.bad))
        is Load.Ok -> {
            val v = load.value
            if (v is Collection<*> && v.isEmpty()) Text(empty, style = T.small) else content(v)
        }
    }
}

@Composable
private fun Header(title: String, subtitle: String?, onBack: (() -> Unit)?) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) {
            Box(
                Modifier.size(40.dp).clip(CircleShape).clickable(onClick = onBack),
                contentAlignment = Alignment.Center
            ) { Ico(R.drawable.ic_back, C.text, 22.dp) }
            Spacer(Modifier.width(8.dp))
        }
        Column {
            Text(title, style = T.title)
            if (subtitle != null) Text(subtitle, style = T.mono)
        }
    }
}

@Composable
private fun ListRow(title: String, sub: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, style = T.h2, modifier = Modifier.weight(1f))
        Text(sub, style = T.small)
        Spacer(Modifier.width(8.dp))
        Ico(R.drawable.ic_chevron, C.muted, 18.dp)
    }
}

@Composable
fun DatabaseScreen() {
    val repo = remember { ReportRepository() }
    var page by remember { mutableStateOf<Page>(Page.Brands) }

    BackHandler(enabled = page !is Page.Brands) {
        val p = page
        page = if (p is Page.Detail) Page.Models(p.brand) else Page.Brands
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        when (val p = page) {
            Page.Brands -> {
                Header("Database", "Phones reported by the community", null)
                val load by rememberLoad(p) { repo.brands() }
                LoadView(load, "No reports yet. Share a result from the Check tab to add the first phone.") { list ->
                    Panel {
                        list.forEachIndexed { i, (name, count) ->
                            if (i > 0) Hairline()
                            ListRow(name, if (count == 1) "1 model" else "$count models") { page = Page.Models(name) }
                        }
                    }
                }
            }
            is Page.Models -> {
                Header(p.brand, "Models", onBack = { page = Page.Brands })
                val load by rememberLoad(p) { repo.models(p.brand) }
                LoadView(load, "No models yet.") { list ->
                    Panel {
                        list.forEachIndexed { i, m ->
                            if (i > 0) Hairline()
                            ListRow(m.name, m.codename) { page = Page.Detail(p.brand, m) }
                        }
                    }
                }
            }
            is Page.Detail -> {
                Header("${p.brand} ${p.model.name}", p.model.codename, onBack = { page = Page.Models(p.brand) })
                val load by rememberLoad(p) { repo.modelBuckets(p.brand, p.model.codename, p.model.name) }
                LoadView(load, "No reports yet.") { buckets -> ModelPanel(buckets, null) }
            }
        }
    }
}
