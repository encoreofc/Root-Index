package com.rootindex.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.rootindex.app.data.model.ModelSummary
import com.rootindex.app.data.model.Status
import com.rootindex.app.data.remote.ReportRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/** Passed and Blocked come from cable tests, which are not built yet. */
private enum class Filter(val label: String) { ALL("All"), PROVEN("Proven"), PASSED("Passed"), BLOCKED("Blocked") }

private sealed interface Load<out V> {
    data object Loading : Load<Nothing>
    data class Ok<V>(val value: V) : Load<V>
    data class Err(val message: String) : Load<Nothing>
}

@Composable
private fun <V> rememberLoad(vararg keys: Any, block: suspend () -> V): State<Load<V>> =
    produceState<Load<V>>(Load.Loading, *keys) {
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
private fun <V> LoadView(load: Load<V>, onRetry: () -> Unit, content: @Composable (V) -> Unit) {
    when (load) {
        Load.Loading -> Text("Loading...", style = T.small)
        is Load.Err -> {
            Text("Database error: ${load.message}", style = T.small.copy(color = C.bad))
            GhostButton("Retry", onClick = onRetry)
        }
        is Load.Ok -> content(load.value)
    }
}

@Composable
private fun SearchBar(query: String, onChange: (String) -> Unit) {
    val shape = RoundedCornerShape(31.dp)
    BasicTextField(
        value = query,
        onValueChange = onChange,
        singleLine = true,
        textStyle = T.body,
        cursorBrush = SolidColor(C.ink),
        modifier = Modifier.fillMaxWidth(),
        decorationBox = { field ->
            Row(
                Modifier.fillMaxWidth().height(62.dp).clip(shape).background(C.glass).border(1.dp, C.glassEdge, shape)
                    .padding(horizontal = 22.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Ico(I.Search, C.muted, 24.dp)
                Spacer(Modifier.width(14.dp))
                Box(Modifier.weight(1f)) {
                    if (query.isEmpty()) Text("Search brand or model", style = T.body.copy(color = C.muted))
                    field()
                }
            }
        }
    )
}

@Composable
private fun FilterTabs(selected: Filter, onSelect: (Filter) -> Unit) {
    Row(Modifier.fillMaxWidth()) {
        Filter.entries.forEach { f ->
            val sel = f == selected
            Column(
                Modifier.weight(1f).selectable(selected = sel, role = Role.Tab) { onSelect(f) },
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    f.label,
                    style = T.section.copy(color = if (sel) C.text else C.muted),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(vertical = 12.dp)
                )
                Box(Modifier.fillMaxWidth().height(3.dp).background(if (sel) C.ink else Color.Transparent))
            }
        }
    }
}

private fun ModelSummary.tagText(): String = when (status) {
    Status.PROVEN -> "Proven · $worked rooted"
    Status.MIXED -> "Mixed · $worked worked, $failed failed"
    Status.FAILED -> "Failed · $failed reported"
    Status.UNVERIFIED -> "Unverified"
}

@Composable
private fun ModelCard(m: ModelSummary, onClick: () -> Unit) {
    Panel {
        Row(Modifier.clickable(onClick = onClick).padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBadge(I.Phone)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(m.name, style = T.h2)
                Text("${m.brand} · ${m.codename}", style = T.small)
                Spacer(Modifier.height(10.dp))
                Tag(m.tagText(), m.status.color())
            }
            Ico(I.Chevron, C.muted, 24.dp)
        }
    }
}

@Composable
fun DatabaseScreen() {
    val repo = remember { ReportRepository() }
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(Filter.ALL) }
    var open by remember { mutableStateOf<ModelSummary?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    val listScroll = rememberScrollState()

    BackHandler(enabled = open != null) { open = null }

    val model = open
    if (model != null) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            BackButton { open = null }
            ScreenTitle(model.name, "${model.brand} · ${model.codename}")
            val load by rememberLoad(model, attempt) { repo.modelBuckets(model.brand, model.codename, model.name) }
            LoadView(load, { attempt++ }) { buckets -> ModelPanels(buckets, null) }
            Spacer(Modifier.height(8.dp))
        }
        return
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(listScroll).padding(horizontal = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        ScreenTitle("Database")
        SearchBar(query) { query = it.take(60) }
        FilterTabs(filter) { filter = it }

        if (filter == Filter.PASSED || filter == Filter.BLOCKED) {
            Text("These results come from Cable Check, which is coming soon.", style = T.small)
        } else {
            val provenOnly = filter == Filter.PROVEN
            val load by rememberLoad(query, provenOnly, attempt) {
                delay(350) // wait for typing to pause
                repo.search(query.trim(), provenOnly)
            }
            LoadView(load, { attempt++ }) { list ->
                if (list.isEmpty()) {
                    Text(
                        if (query.isBlank()) "No reports yet. Run a Root Check on a rooted phone to add the first one."
                        else "No matching phone found.",
                        style = T.small
                    )
                }
                list.forEach { m -> ModelCard(m) { open = m } }
                if (list.size >= ReportRepository.SEARCH_LIMIT) Text("Search to find more phones.", style = T.small)
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}
