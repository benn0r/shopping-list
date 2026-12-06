package ch.benn0r.shoppinglist.ui

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ch.benn0r.shoppinglist.R
import ch.benn0r.shoppinglist.catalog.foldedWords
import ch.benn0r.shoppinglist.data.AppStore
import ch.benn0r.shoppinglist.model.ListViewMode
import ch.benn0r.shoppinglist.model.ShoppingSession
import ch.benn0r.shoppinglist.model.StoreDefinition
import kotlinx.coroutines.launch
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShoppingScreen(store: AppStore, modifier: Modifier = Modifier) {
    var history by remember { mutableStateOf<ShoppingSession?>(null) }
    Scaffold(modifier = modifier, contentWindowInsets = WindowInsets(0), topBar = { TopAppBar(title = { Text(stringResource(R.string.shopping)) }) }) { padding ->
        val session = store.activeSession
        Box(Modifier.padding(padding)) {
            if (session != null) ActiveShopping(store, session) else ShoppingSetup(store) { history = it }
        }
    }
    history?.let { HistoryDetailsSheet(it) { history = null } }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ShoppingSetup(store: AppStore, showHistory: (ShoppingSession) -> Unit) {
    var selectedStore by remember { mutableStateOf<StoreDefinition?>(store.stores.firstOrNull()) }
    var selectedLists by remember { mutableStateOf(setOf(store.activeListID)) }
    var storeMenuOpen by remember { mutableStateOf(false) }
    val completed = store.sessions.filter { it.completedAt != null }
    val context = LocalContext.current

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            ExposedDropdownMenuBox(
                expanded = storeMenuOpen, onExpandedChange = { storeMenuOpen = it },
                modifier = Modifier.padding(16.dp).testTag("shopping-store-picker"),
            ) {
                OutlinedTextField(
                    value = selectedStore?.name ?: stringResource(R.string.choose_store),
                    onValueChange = {}, readOnly = true, label = { Text(stringResource(R.string.store)) },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(storeMenuOpen) },
                    modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
                )
                androidx.compose.material3.DropdownMenu(expanded = storeMenuOpen, onDismissRequest = { storeMenuOpen = false }) {
                    for (value in store.stores) {
                        DropdownMenuItem(text = { Text(value.name) }, onClick = {
                            selectedStore = value
                            storeMenuOpen = false
                        })
                    }
                }
            }
        }
        item { SectionTitle(stringResource(R.string.shopping_lists)) }
        items(store.lists, key = { it.id }) { list ->
            ListItem(
                headlineContent = { Text(list.name) },
                trailingContent = { if (list.id in selectedLists) Icon(Icons.Filled.Check, null, tint = ShoppingAccent) },
                modifier = Modifier.clickable {
                    selectedLists = if (list.id in selectedLists) selectedLists - list.id else selectedLists + list.id
                }.testTag("shopping-list-${list.name}"),
            )
        }
        item {
            Button(
                onClick = { selectedStore?.let { store.startShopping(it, selectedLists) } },
                enabled = selectedStore != null && selectedLists.isNotEmpty(),
                colors = ButtonDefaults.buttonColors(containerColor = ShoppingAccent),
                modifier = Modifier.fillMaxWidth().padding(16.dp).height(50.dp).testTag("start-shopping-button"),
            ) { Text(stringResource(R.string.start_shopping)) }
        }
        item { SectionTitle(stringResource(R.string.shopping_history)) }
        if (completed.isEmpty()) {
            item {
                EmptyState(
                    Icons.Filled.History, stringResource(R.string.no_shopping_history),
                    stringResource(R.string.completed_shopping_trips_will_appear_here),
                )
            }
        } else {
            items(completed, key = { it.id }) { session ->
                ListItem(
                    headlineContent = { Text(session.store.name) },
                    supportingContent = { Text(formatDate(context, session.completedAt ?: 0)) },
                    trailingContent = {
                        IconButton(onClick = { store.deleteSessions(setOf(session.id)) }) {
                            Icon(Icons.Filled.Delete, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    },
                    modifier = Modifier.clickable { showHistory(session) }.testTag("shopping-history-row"),
                )
            }
        }
    }
}

@Composable
private fun ActiveShopping(store: AppStore, session: ShoppingSession) {
    val scope = rememberCoroutineScope()
    val available = session.listIDs.flatMap { store.items[it].orEmpty() }.filter { item ->
        item.stores.isEmpty() || item.stores.any { storeNamesMatch(it, session.store.name) }
    }
    LazyVerticalGrid(
        columns = GridCells.Fixed(GRID_COLUMNS),
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalArrangement = Arrangement.spacedBy(if (store.viewMode == ListViewMode.tiles) 16.dp else 0.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(
                    Modifier.size(40.dp).background(ShoppingAccent.copy(alpha = 0.12f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Filled.Storefront, null, tint = ShoppingAccent) }
                Column {
                    Text(session.store.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(
                        session.listNames.joinToString(", "), style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        if (available.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                EmptyState(Icons.Filled.ShoppingCart, stringResource(R.string.no_items), stringResource(R.string.no_matching_items_remain))
            }
        } else {
            itemCollection(available, store.viewMode, store.showCategoryLabels, key = "open") {
                scope.launch { store.purchase(it) }
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            Row(
                Modifier.padding(top = 20.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Filled.CheckCircle, null, tint = ShoppingAccent)
                Text(stringResource(R.string.purchased_items), style = MaterialTheme.typography.titleMedium, color = ShoppingAccent)
            }
        }
        if (session.purchasedItems.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(stringResource(R.string.nothing_purchased_yet), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            itemCollection(session.purchasedItems.map { it.item }, store.viewMode, store.showCategoryLabels, key = "bought") { item ->
                session.purchasedItems.firstOrNull { it.item.id == item.id }?.let { scope.launch { store.restore(it) } }
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            Button(
                onClick = { store.finishShopping() },
                colors = ButtonDefaults.buttonColors(containerColor = ShoppingAccent),
                modifier = Modifier.padding(top = 20.dp).testTag("finish-shopping-button"),
            ) { Text(stringResource(R.string.finish_shopping)) }
        }
    }
}

/** Whether a product's store (from Open Food Facts) is the store you're in. */
fun storeNamesMatch(candidate: String, configured: String): Boolean {
    val left = foldedWords(candidate)
    val right = foldedWords(configured)
    return left.isNotEmpty() && right.isNotEmpty() && (left == right || left.contains(right) || right.contains(left))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HistoryDetailsSheet(session: ShoppingSession, onDismiss: () -> Unit) {
    val context = LocalContext.current
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        LazyColumn(modifier = Modifier.exposeTestTags(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Text(
                    session.store.name, style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                )
            }
            item { DetailRow(stringResource(R.string.started), formatDate(context, session.startedAt)) }
            session.completedAt?.let { item { DetailRow(stringResource(R.string.completed), formatDate(context, it)) } }
            item { DetailRow(stringResource(R.string.shopping_lists), session.listNames.joinToString(", ")) }
            item { SectionTitle(stringResource(R.string.purchased_items)) }
            items(session.purchasedItems, key = { it.id }) { purchase ->
                ListItem(
                    headlineContent = { Text(amount(purchase.item) + purchase.item.label) },
                    supportingContent = { Text(formatDate(context, purchase.purchasedAt)) },
                )
            }
        }
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text, style = MaterialTheme.typography.labelLarge, color = ShoppingAccent,
        modifier = modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 4.dp),
    )
}

@Composable
fun EmptyState(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, message: String) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 28.dp, horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.outline, modifier = Modifier.size(40.dp))
        Spacer(Modifier.height(10.dp))
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(message, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
    }
}

fun formatDate(context: android.content.Context, millis: Long): String {
    val date = Date(millis)
    return "${DateFormat.getMediumDateFormat(context).format(date)} ${DateFormat.getTimeFormat(context).format(date)}"
}
