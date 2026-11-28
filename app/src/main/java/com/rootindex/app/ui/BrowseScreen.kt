package com.rootindex.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.rootindex.app.data.model.ModelRef
import com.rootindex.app.data.model.RootType
import com.rootindex.app.data.remote.ReportRepository
import kotlinx.coroutines.CancellationException

private sealed interface Page {
    data object Brands : Page
    data class Models(val brand: String) : Page
    data class Detail(val brand: String, val model: ModelRef) : Page
}

private sealed interface Load<out T> {
    data object Loading : Load<Nothing>
    data class Ok<T>(val value: T) : Load<T>
    data class Err(val message: String) : Load<Nothing>
}

@Composable
private fun <T> rememberLoad(key: Any, block: suspend () -> T): State<Load<T>> =
    produceState<Load<T>>(Load.Loading, key) {
        value = try {
            Load.Ok(block())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Load.Err(e.message ?: "Could not reach the database")
        }
    }

@Composable
fun BrowseScreen(onClose: () -> Unit) {
    val repo = remember { ReportRepository() }
    var page by remember { mutableStateOf<Page>(Page.Brands) }

    BackHandler {
        val p = page
        when (p) {
            Page.Brands -> onClose()
            is Page.Models -> page = Page.Brands
            is Page.Detail -> page = Page.Models(p.brand)
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        when (val p = page) {
            Page.Brands -> {
                Text("Brands", style = MaterialTheme.typography.headlineSmall)
                val load by rememberLoad(p) { repo.brands() }
                LoadView(load, empty = "No reports yet. Be the first to submit one.") { list ->
                    list.forEach { (name, count) ->
                        ListRow(name, "$count models") { page = Page.Models(name) }
                    }
                }
            }
            is Page.Models -> {
                Text(p.brand, style = MaterialTheme.typography.headlineSmall)
                val load by rememberLoad(p) { repo.models(p.brand) }
                LoadView(load, empty = "No models yet.") { list ->
                    list.forEach { m -> ListRow(m.name, m.codename) { page = Page.Detail(p.brand, m) } }
                }
            }
            is Page.Detail -> {
                Text("${p.brand} ${p.model.name}", style = MaterialTheme.typography.headlineSmall)
                Text(p.model.codename, style = MaterialTheme.typography.bodySmall)
                val load by rememberLoad(p) { repo.modelBuckets(p.brand, p.model.codename, p.model.name) }
                LoadView(load, empty = "No reports yet.") { buckets ->
                    BucketCard(
                        "Persistent root", "Bootloader unlock + flash",
                        buckets.firstOrNull { it.rootType == RootType.PERSISTENT.key }
                    )
                    val temps = buckets.filter { it.rootType == RootType.TEMP.key }.sortedByDescending { it.patch }
                    Text("Temp root by security patch", style = MaterialTheme.typography.titleSmall)
                    if (temps.isEmpty()) BucketCard("Temp root", null, null)
                    temps.forEach { BucketCard("Patch ${it.patch}", null, it) }
                }
            }
        }
    }
}

@Composable
private fun ListRow(title: String, sub: String, onClick: () -> Unit) {
    Card(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(sub, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun <T> LoadView(load: Load<T>, empty: String, content: @Composable (T) -> Unit) {
    when (load) {
        Load.Loading -> Text("Loading...", style = MaterialTheme.typography.bodyMedium)
        is Load.Err -> Text("Database error: ${load.message}", color = MaterialTheme.colorScheme.error)
        is Load.Ok -> {
            val v = load.value
            if (v is Collection<*> && v.isEmpty()) Text(empty) else content(v)
        }
    }
}
