package ch.benn0r.shoppinglist.ui

import android.text.format.DateFormat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.Image
import ch.benn0r.shoppinglist.DebugOptions
import ch.benn0r.shoppinglist.R
import ch.benn0r.shoppinglist.catalog.GroceryCategoryCatalog
import ch.benn0r.shoppinglist.data.AppStore
import ch.benn0r.shoppinglist.model.ShoppingItem
import coil3.compose.AsyncImage
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShoppingListScreen(store: AppStore, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    var newItem by rememberSaveable { mutableStateOf("") }
    var selectedItem by remember { mutableStateOf<ShoppingItem?>(null) }
    var scannerOpen by remember { mutableStateOf(false) }
    var listMenuOpen by remember { mutableStateOf(false) }
    var refreshing by remember { mutableStateOf(false) }
    /** The item one-tap shopping just checked off, offered for undo for a few seconds. */
    var checkedOff by remember { mutableStateOf<ShoppingItem?>(null) }
    var undoTimer by remember { mutableStateOf<Job?>(null) }

    fun checkOff(item: ShoppingItem) {
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        checkedOff = item
        scope.launch { store.checkOff(item) }
        undoTimer?.cancel()
        undoTimer = scope.launch {
            delay(4_000)
            checkedOff = null
        }
    }

    // Sync every minute while the list is shown.
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000)
            store.backgroundSync()
        }
    }
    // While the server matches or draws icons, check that list every 3 s for 30 s, then every 10 s
    // for up to 3 minutes: drawing a new icon can take a minute or more.
    LaunchedEffect(store.activeListID, store.activeListHasPendingIcons) {
        if (!store.activeListHasPendingIcons) return@LaunchedEffect
        for (round in 0 until 27) {
            delay(if (round < 10) 3_000 else 10_000)
            store.sync(reportErrors = false)
            if (!store.activeListHasPendingIcons) return@LaunchedEffect
        }
    }
    // Demo screenshots open the scanner or an item straight away.
    LaunchedEffect(Unit) {
        if (!store.isDemo) return@LaunchedEffect
        delay(400)
        when (DebugOptions.demoScreen) {
            "scanner", "product" -> scannerOpen = true
            "item" -> selectedItem = store.activeItems.firstOrNull()
        }
    }

    Scaffold(
        modifier = modifier,
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                title = { Text(store.activeList.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                actions = {
                    Box {
                        IconButton(onClick = { listMenuOpen = true }, modifier = Modifier.testTag("choose-list")) {
                            Icon(
                                Icons.AutoMirrored.Filled.FormatListBulleted,
                                stringResource(R.string.choose_list), tint = ShoppingAccent,
                            )
                        }
                        DropdownMenu(expanded = listMenuOpen, onDismissRequest = { listMenuOpen = false }) {
                            for (list in store.lists) {
                                DropdownMenuItem(
                                    text = { Text(list.name) },
                                    trailingIcon = {
                                        if (list.id == store.activeListID) Icon(Icons.Filled.Check, null)
                                    },
                                    onClick = {
                                        listMenuOpen = false
                                        store.selectList(list.id)
                                    },
                                )
                            }
                        }
                    }
                },
            )
        },
        bottomBar = {
            Column(Modifier.imePadding()) {
                AnimatedVisibility(
                    checkedOff != null,
                    enter = slideInVertically { it } + fadeIn(),
                    exit = slideOutVertically { it } + fadeOut(),
                ) {
                    checkedOff?.let { item ->
                        UndoBanner(item) {
                            undoTimer?.cancel()
                            checkedOff = null
                            scope.launch { store.undoCheckOff(item) }
                        }
                    }
                }
                Composer(
                    value = newItem,
                    onValueChange = { newItem = it },
                    onSubmit = {
                        val label = newItem
                        newItem = ""
                        scope.launch { store.addItem(label) }
                    },
                    onScan = { scannerOpen = true },
                )
            }
        },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = {
                scope.launch {
                    refreshing = true
                    store.sync()
                    refreshing = false
                }
            },
            modifier = Modifier.padding(padding).fillMaxSize(),
        ) {
            if (store.activeItems.isEmpty()) {
                EmptyList()
                return@PullToRefreshBox
            }
            LazyVerticalGrid(
                columns = GridCells.Fixed(GRID_COLUMNS),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalArrangement = Arrangement.spacedBy(if (store.viewMode.name == "tiles") 16.dp else 0.dp),
                modifier = Modifier.fillMaxSize().testTag("item-list"),
            ) {
                itemCollection(
                    items = store.activeItems,
                    mode = store.viewMode,
                    showCategoryLabels = store.showCategoryLabels,
                    details = if (store.oneTapShopping) ({ selectedItem = it }) else null,
                ) { item -> if (store.oneTapShopping) checkOff(item) else selectedItem = item }
            }
        }
    }

    selectedItem?.let { item -> ItemDetailsSheet(store, item) { selectedItem = null } }
    if (scannerOpen) ScannerScreen(store) { scannerOpen = false }
    store.errorMessage?.let { message ->
        AlertDialog(
            onDismissRequest = { store.errorMessage = null },
            title = { Text(stringResource(R.string.error)) },
            text = { Text(message) },
            confirmButton = { TextButton(onClick = { store.errorMessage = null }) { Text(stringResource(R.string.ok)) } },
        )
    }
}

/** Shown instead of the items when the list is empty: the tote bag from the start-up artwork. */
@Composable
private fun EmptyList() {
    // Scrollable so pull to refresh still works on an empty list.
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 32.dp)
            .testTag("empty-list"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Image(
            painterResource(R.drawable.empty_list), contentDescription = null,
            modifier = Modifier.height(170.dp).padding(bottom = 16.dp),
        )
        Text(stringResource(R.string.your_list_is_empty), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        Text(
            stringResource(R.string.add_items_below_or_scan_a_barcode),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun UndoBanner(item: ShoppingItem, onUndo: () -> Unit) {
    Surface(
        shape = CircleShape,
        tonalElevation = 6.dp,
        shadowElevation = 3.dp,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).testTag("check-off-banner"),
    ) {
        Row(
            Modifier.padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(Icons.Filled.CheckCircle, null, tint = ShoppingAccent)
            Text(
                stringResource(R.string.x_checked_off, item.label), maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
            )
            TextButton(onClick = onUndo, modifier = Modifier.testTag("undo-check-off")) {
                Text(stringResource(R.string.undo), fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun Composer(value: String, onValueChange: (String) -> Unit, onSubmit: () -> Unit, onScan: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Column {
            HorizontalDivider(color = ShoppingAccent.copy(alpha = 0.12f))
            Row(
                Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = value,
                    onValueChange = onValueChange,
                    placeholder = { Text(stringResource(R.string.add_ellipsis)) },
                    singleLine = true,
                    shape = RoundedCornerShape(50),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { onSubmit() }),
                    colors = OutlinedTextFieldDefaults.colors(
                        unfocusedBorderColor = ShoppingAccent.copy(alpha = 0.16f),
                        focusedContainerColor = MaterialTheme.colorScheme.surface,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                    ),
                    modifier = Modifier.weight(1f).testTag("add-item-field"),
                )
                FilledIconButton(
                    onClick = onScan,
                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = ShoppingAccent),
                    modifier = Modifier.size(52.dp).testTag("scan-item-button"),
                ) {
                    Icon(Icons.Filled.CameraAlt, stringResource(R.string.scan_product), tint = Color.White)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ItemDetailsSheet(store: AppStore, item: ShoppingItem, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val category = GroceryCategoryCatalog.category(item)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.exposeTestTags().fillMaxWidth().padding(bottom = 24.dp)) {
            Text(
                item.label, style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            )
            item.imageURL?.let {
                AsyncImage(it, null, modifier = Modifier.fillMaxWidth().height(180.dp).padding(8.dp))
            }
            val format = DateFormat.getMediumDateFormat(context)
            val time = DateFormat.getTimeFormat(context)
            val added = Date(item.addedAt)
            DetailRow(stringResource(R.string.added), "${format.format(added)} ${time.format(added)}")
            item.barcode?.let { DetailRow(stringResource(R.string.barcode), it) }
            item.brand?.let { DetailRow(stringResource(R.string.brand), it) }
            ListItem(
                headlineContent = { Text(stringResource(R.string.category)) },
                trailingContent = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(category.icon, null, tint = category.accent, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(category.title), color = category.accent)
                    }
                },
            )
            item.quantity?.let {
                DetailRow(stringResource(R.string.quantity), formatNumber(it) + (item.unit?.let { unit -> " $unit" } ?: ""))
            }
            item.productSource?.let { DetailRow(stringResource(R.string.source), it) }
            item.productType?.let { DetailRow(stringResource(R.string.product_type), it) }
            item.remoteSpecification?.takeIf { it.isNotEmpty() }?.let {
                DetailRow(stringResource(R.string.provider_details), it)
            }
            store.lists.firstOrNull { it.id == item.sourceListID }?.let {
                DetailRow(stringResource(R.string.shopping_list), it.name)
            }
            DetailRow(
                stringResource(R.string.stores),
                item.stores.joinToString(", ").ifEmpty { stringResource(R.string.unknown) },
            )
            TextButton(
                onClick = {
                    scope.launch {
                        store.remove(item)
                        onDismiss()
                    }
                },
                modifier = Modifier.padding(horizontal = 12.dp),
            ) { Text(stringResource(R.string.remove), color = MaterialTheme.colorScheme.error) }
        }
    }
}

@Composable
fun DetailRow(label: String, value: String) {
    ListItem(
        headlineContent = { Text(label) },
        trailingContent = {
            Text(value, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        },
    )
}
