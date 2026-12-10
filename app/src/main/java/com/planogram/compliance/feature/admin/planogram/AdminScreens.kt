package com.planogram.compliance.feature.admin.planogram

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.planogram.compliance.app.Workspace
import com.planogram.compliance.domain.model.Planogram
import com.planogram.compliance.domain.model.PlanogramKey
import com.planogram.compliance.domain.model.Shelf
import com.planogram.compliance.ui.components.*
import java.util.UUID

@Composable
internal fun AdminDashboard(state: Workspace, create: () -> Unit, edit: (Planogram) -> Unit) {
    Heading("Planograms", "Create display layouts and manage their versions.")
    PrimaryAction("Create planogram", !state.loading, create)
    if (!state.loading && state.error == null && state.plans.isEmpty()) Text("No planograms yet.")
    state.plans.groupBy { it.key.id }.values.toList().asReversed().forEach { history ->
        val ordered = history.sortedByDescending { it.key.version }
        val latest = ordered.first()
        var expanded by rememberSaveable(latest.key.id) { mutableStateOf(false) }
        Section {
            Text(latest.name, style = MaterialTheme.typography.titleLarge)
            Text("${latest.key.id} · Latest v${latest.key.version}")
            Text("${latest.shelves.size} shelves · ${latest.shelves.sumOf { it.orderedFacings.size }} facings")
            ShelfVisuals(latest.shelves)
            TextButton(onClick = { edit(latest) }) { Text("Edit as new version") }
            TextButton(onClick = { expanded = !expanded }) { Text(if (expanded) "Hide history" else "Version history") }
            if (expanded) ordered.forEach { version ->
                TextButton(onClick = { edit(version) }) { Text("v${version.key.version} · ${version.name}") }
            }
        }
    }
}

private val shelfSaver = listSaver<List<List<String>>, ArrayList<String>>(
    save = { rows -> rows.map { ArrayList(it) } },
    restore = { rows -> rows.map { it.toList() } },
)

@Composable
internal fun PlanogramEditor(
    state: Workspace,
    layout: Planogram?,
    save: (PlanogramKey?, String, List<Shelf>, String) -> Unit,
) {
    var name by rememberSaveable(layout?.key) { mutableStateOf(layout?.name.orEmpty()) }
    var rows by rememberSaveable(layout?.key, stateSaver = shelfSaver) {
        mutableStateOf(layout?.shelves?.map { it.orderedFacings } ?: listOf(emptyList()))
    }
    var activeShelf by rememberSaveable { mutableIntStateOf(0) }
    var search by rememberSaveable { mutableStateOf("") }
    val requestId = rememberSaveable { UUID.randomUUID().toString() }
    val draft = ShelfDraft(rows)
    val matches = state.plans.filter {
        it.key.id != layout?.key?.id && (
            it.name.equals(name.trim(), ignoreCase = true) || it.shelves.map { row -> row.orderedFacings } == rows
        )
    }

    Heading(if (layout == null) "Create planogram" else "Edit planogram", "Build the expected display shelf by shelf.")
    OutlinedTextField(name, { name = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Planogram name") }, singleLine = true)
    if (matches.isNotEmpty()) {
        Text("Similar name or layout: ${matches.joinToString { it.key.id }.take(120)}",
            color = MaterialTheme.colorScheme.error)
    }
    Section {
        Text("Expected layout", style = MaterialTheme.typography.titleMedium)
        ShelfVisuals(draft.shelves())
    }
    rows.forEachIndexed { shelf, facings ->
        Section {
            Text("Shelf ${shelf + 1} · ${facings.size} facings", style = MaterialTheme.typography.titleMedium)
            TextButton(onClick = { activeShelf = shelf }) { Text(if (activeShelf == shelf) "Catalogue target" else "Add products to shelf ${shelf + 1}") }
            TextButton(onClick = {
                rows = draft.removeShelf(shelf).rows
                activeShelf = activeShelf.coerceAtMost(rows.lastIndex.coerceAtLeast(0))
            }) { Text("Remove shelf ${shelf + 1}") }
            facings.forEachIndexed { position, sku ->
                Text("${position + 1}. ${state.products.find { it.sku == sku }?.name ?: sku} · $sku")
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    TextButton(onClick = { rows = draft.move(shelf, position, -1).rows }, enabled = position > 0) { Text("Earlier") }
                    TextButton(onClick = { rows = draft.move(shelf, position, 1).rows }, enabled = position < facings.lastIndex) { Text("Later") }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    TextButton(onClick = { rows = draft.addFacing(shelf, position).rows }) { Text("+ Facing") }
                    TextButton(onClick = { rows = draft.removeFacing(shelf, position).rows }) { Text("Remove") }
                }
            }
        }
    }
    OutlinedButton(onClick = {
        rows = draft.addShelf().rows
        activeShelf = rows.lastIndex
    }) { Text("Add shelf") }
    Section {
        Text("Product catalogue", style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(search, { search = it }, label = { Text("Search product or SKU") }, singleLine = true)
        val visible = state.products.filter { it.name.contains(search, true) || it.sku.contains(search, true) }
        if (visible.isEmpty()) Text("No products match.")
        visible.forEach { product ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                product.referenceImage?.let { AsyncImage(it, null, Modifier.size(40.dp)) }
                Column(Modifier.weight(1f)) { Text(product.name); Text(product.sku, style = MaterialTheme.typography.labelMedium) }
                TextButton(enabled = activeShelf in rows.indices, onClick = { rows = draft.add(activeShelf, product.sku).rows }) {
                    Text("Add to shelf ${activeShelf + 1}")
                }
            }
        }
    }
    PrimaryAction(
        if (matches.isEmpty()) "Save version" else "Save separate planogram",
        !state.loading && name.isNotBlank() && rows.isNotEmpty() && rows.all { it.isNotEmpty() },
    ) { save(layout?.key, name, draft.shelves(), requestId) }
}
