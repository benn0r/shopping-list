package ch.benn0r.shoppinglist.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import ch.benn0r.shoppinglist.R
import ch.benn0r.shoppinglist.data.AppStore
import ch.benn0r.shoppinglist.data.Providers
import ch.benn0r.shoppinglist.model.AppLanguage
import ch.benn0r.shoppinglist.model.ListViewMode
import ch.benn0r.shoppinglist.model.ProductLabelStyle
import ch.benn0r.shoppinglist.model.ProductLanguage
import ch.benn0r.shoppinglist.model.ProviderConfiguration
import ch.benn0r.shoppinglist.model.ProviderKind
import ch.benn0r.shoppinglist.model.ProviderList
import ch.benn0r.shoppinglist.model.ShoppingListDefinition
import ch.benn0r.shoppinglist.model.StorageMode
import ch.benn0r.shoppinglist.model.StoreDefinition
import ch.benn0r.shoppinglist.model.SyncTarget
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(store: AppStore, modifier: Modifier = Modifier) {
    var editedList by remember { mutableStateOf<ShoppingListDefinition?>(null) }
    var addingList by remember { mutableStateOf(false) }
    var editedStore by remember { mutableStateOf<StoreDefinition?>(null) }
    var addingStore by remember { mutableStateOf(false) }
    var customBarcodesOpen by remember { mutableStateOf(false) }

    Scaffold(modifier = modifier, contentWindowInsets = WindowInsets(0), topBar = { TopAppBar(title = { Text(stringResource(R.string.settings)) }) }) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize().testTag("settings"), contentPadding = PaddingValues(bottom = 32.dp)) {
            item { SectionTitle(stringResource(R.string.appearance)) }
            item {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.list_view)) },
                    trailingContent = {
                        SingleChoiceSegmentedButtonRow(Modifier.testTag("list-view-picker")) {
                            ListViewMode.entries.forEachIndexed { index, mode ->
                                SegmentedButton(
                                    selected = store.viewMode == mode,
                                    onClick = {
                                        store.viewMode = mode
                                        store.save()
                                    },
                                    shape = SegmentedButtonDefaults.itemShape(index, ListViewMode.entries.size),
                                ) { Text(stringResource(if (mode == ListViewMode.list) R.string.list else R.string.tiles)) }
                            }
                        }
                    },
                )
            }
            item {
                SwitchRow(stringResource(R.string.show_category_labels), null, store.showCategoryLabels, "show-category-labels") {
                    store.showCategoryLabels = it
                    store.save()
                }
            }
            item {
                SwitchRow(
                    stringResource(R.string.one_tap_shopping),
                    stringResource(R.string.tap_an_item_to_check_it_off_hold_it_for_details),
                    store.oneTapShopping, "one-tap-shopping",
                ) {
                    store.oneTapShopping = it
                    store.save()
                }
            }
            item {
                // Languages are listed by their own names; only "Automatic" is translated.
                ChoiceRow(
                    stringResource(R.string.app_language), AppLanguage.entries, store.appLanguage,
                    title = { if (it == AppLanguage.automatic) stringResource(R.string.automatic) else it.title },
                    tag = "app-language-picker",
                ) {
                    store.appLanguage = it
                    store.save()
                }
            }

            item { SectionTitle(stringResource(R.string.shopping_lists)) }
            items(store.lists, key = { it.id }) { list ->
                ListItem(headlineContent = { Text(list.name) }, modifier = Modifier.clickable { editedList = list })
            }
            item { AddRow(stringResource(R.string.add_list), "add-list-button") { addingList = true } }

            item { SectionTitle(stringResource(R.string.stores)) }
            items(store.stores, key = { it.id }) { value ->
                ListItem(headlineContent = { Text(value.name) }, modifier = Modifier.clickable { editedStore = value })
            }
            item { AddRow(stringResource(R.string.add_store), "add-store-button") { addingStore = true } }

            item { SectionTitle(stringResource(R.string.product_lookup)) }
            item {
                ChoiceRow(
                    stringResource(R.string.product_language), ProductLanguage.entries, store.lookupPreferences.language,
                    title = { stringResource(it.title) }, tag = "product-language-picker",
                ) {
                    store.lookupPreferences = store.lookupPreferences.copy(language = it)
                    store.save()
                }
            }
            item {
                ChoiceRow(
                    stringResource(R.string.item_label), ProductLabelStyle.entries, store.lookupPreferences.labelStyle,
                    title = { stringResource(it.title) }, tag = "item-label-picker",
                ) {
                    store.lookupPreferences = store.lookupPreferences.copy(labelStyle = it)
                    store.save()
                }
            }
            item {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.custom_barcodes)) },
                    trailingContent = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("${store.customBarcodes.size}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.outline)
                        }
                    },
                    modifier = Modifier.clickable { customBarcodesOpen = true }.testTag("custom-barcodes-button"),
                )
            }
            item { Footnote(stringResource(R.string.custom_labels_take_priority_over_online_product_databases)) }

            cloudAccountSection(store)
            if (store.storageMode == StorageMode.online && store.isCloudSignedIn) householdSection(store)
            for (kind in ProviderKind.connectable) providerSection(store, kind)

            item { SectionTitle(stringResource(R.string.product_data_providers)) }
            item { LinkRow("Open Food Facts", "Food, drinks, ingredients, and nutrition", "https://world.openfoodfacts.org") }
            item { LinkRow("Open Products Facts", "Household and everyday non-food products", "https://world.openproductsfacts.org") }
            item { LinkRow("Open Beauty Facts", "Cosmetics, hygiene, and personal care", "https://world.openbeautyfacts.org") }
            item { LinkRow("Open Pet Food Facts", "Pet food and nutritional information", "https://world.openpetfoodfacts.org") }
            item {
                Footnote(stringResource(R.string.product_information_is_supplied_by_third_parties_and_may_be))
            }
            item { SectionTitle(stringResource(R.string.credits)) }
            item { LinkRow("Food Icon Pack", "Grocery icon license", "https://foodiconpack.com/license") }
            item { Footnote(stringResource(R.string.shopping_list_is_an_independent_application_and_is_not_affil)) }
        }
    }

    editedList?.let { ListEditor(store, it, isNew = false) { editedList = null } }
    if (addingList) ListEditor(store, ShoppingListDefinition(name = ""), isNew = true) { addingList = false }
    editedStore?.let { StoreEditor(store, it, isNew = false) { editedStore = null } }
    if (addingStore) StoreEditor(store, StoreDefinition(name = ""), isNew = true) { addingStore = false }
    if (customBarcodesOpen) CustomBarcodeManager(store) { customBarcodesOpen = false }
}

@Composable
fun SwitchRow(title: String, subtitle: String?, checked: Boolean, tag: String, onChange: (Boolean) -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = subtitle?.let { { Text(it) } },
        trailingContent = { Switch(checked = checked, onCheckedChange = onChange, modifier = Modifier.testTag(tag)) },
        modifier = Modifier.clickable { onChange(!checked) },
    )
}

@Composable
fun <T> ChoiceRow(
    label: String,
    options: List<T>,
    selection: T,
    title: @Composable (T) -> String,
    tag: String,
    onSelect: (T) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    ListItem(
        headlineContent = { Text(label) },
        trailingContent = {
            Column {
                Text(title(selection), color = ShoppingAccent)
                DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                    for (option in options) {
                        DropdownMenuItem(text = { Text(title(option)) }, onClick = {
                            open = false
                            onSelect(option)
                        })
                    }
                }
            }
        },
        modifier = Modifier.clickable { open = true }.testTag(tag),
    )
}

@Composable
private fun AddRow(title: String, tag: String, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(title, color = ShoppingAccent) },
        leadingContent = { Icon(Icons.Filled.Add, null, tint = ShoppingAccent) },
        modifier = Modifier.clickable(onClick = onClick).testTag(tag),
    )
}

@Composable
fun Footnote(text: String, modifier: Modifier = Modifier) {
    Text(
        text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(horizontal = 16.dp, vertical = 6.dp),
    )
}

@Composable
private fun LinkRow(title: String, detail: String, url: String) {
    val context = LocalContext.current
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(detail) },
        trailingContent = { Icon(Icons.AutoMirrored.Filled.OpenInNew, null, modifier = Modifier.size(18.dp)) },
        modifier = Modifier.clickable { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) },
    )
}

private fun LazyListScope.providerSection(store: AppStore, kind: ProviderKind) {
    item(key = "provider-${kind.name}") {
        val configuration = store.providerConfigurations[kind] ?: ProviderConfiguration()
        fun update(value: ProviderConfiguration) = store.updateProvider(kind, value)
        Column {
            SectionTitle(stringResource(R.string.x_sync, kind.title))
            SwitchRow(stringResource(R.string.enable_x_sync, kind.title), null, configuration.enabled, "enable-${kind.name}-sync") {
                update(configuration.copy(enabled = it))
            }
            if (configuration.enabled) {
                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SettingsField(
                        if (kind == ProviderKind.bring) stringResource(R.string.api_url_optional) else stringResource(R.string.server_url),
                        configuration.serverURL, if (kind == ProviderKind.bring) "bring-api-url" else "${kind.name}-server-url",
                        KeyboardType.Uri,
                    ) { update(configuration.copy(serverURL = it)) }
                    if (kind != ProviderKind.server) {
                        SettingsField(
                            stringResource(if (kind == ProviderKind.bring) R.string.email else R.string.username),
                            configuration.username, "${kind.name}-username",
                            if (kind == ProviderKind.bring) KeyboardType.Email else KeyboardType.Text,
                        ) { update(configuration.copy(username = it)) }
                    }
                    SettingsField(
                        stringResource(
                            when (kind) {
                                ProviderKind.bring -> R.string.password
                                ProviderKind.mealie -> R.string.api_token
                                else -> R.string.api_key
                            },
                        ),
                        configuration.secret, "${kind.name}-secret", KeyboardType.Password, secret = true,
                    ) { update(configuration.copy(secret = it)) }
                }
                if (kind == ProviderKind.server) {
                    Footnote(stringResource(R.string.create_an_api_key_in_the_server_s_web_interface_under_settin))
                }
            }
        }
    }
}

@Composable
private fun SettingsField(
    label: String,
    value: String,
    tag: String,
    keyboard: KeyboardType,
    secret: Boolean = false,
    onChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value, onValueChange = onChange, label = { Text(label) }, singleLine = true,
        visualTransformation = if (secret) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard, autoCorrectEnabled = false),
        modifier = Modifier.fillMaxWidth().testTag(tag),
    )
}

/** Where a new list is stored. */
enum class ListStorage { local, cloud, connected }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ListEditor(store: AppStore, original: ShoppingListDefinition, isNew: Boolean, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var list by remember { mutableStateOf(original) }
    val hasConnected = ProviderKind.connectable.any { store.providerConfigurations[it]?.enabled == true }
    /** Online stores new lists in Cloud, offline on this phone; both can use connected services. */
    val storageOptions = listOf(if (store.storageMode == StorageMode.online) ListStorage.cloud else ListStorage.local) +
        if (hasConnected) listOf(ListStorage.connected) else emptyList()
    var storage by remember {
        mutableStateOf(
            when (original.syncTarget?.provider) {
                null -> if (isNew) storageOptions.first() else ListStorage.local
                ProviderKind.cloud -> ListStorage.cloud
                else -> ListStorage.connected
            },
        )
    }
    var remoteLists by remember { mutableStateOf(listOf<ProviderList>()) }
    var loadingRemote by remember { mutableStateOf(false) }
    var remoteError by remember { mutableStateOf<String?>(null) }
    var working by remember { mutableStateOf(false) }
    var cloudFailure by remember { mutableStateOf<String?>(null) }
    var infoOpen by remember { mutableStateOf(false) }
    var reload by remember { mutableStateOf(0) }
    val name = list.name.trim()
    val canSave = name.isNotEmpty() && (!isNew || when (storage) {
        ListStorage.local -> true
        ListStorage.cloud -> store.isCloudSignedIn
        ListStorage.connected -> list.syncTarget?.remoteListID?.isNotEmpty() == true
    })

    LaunchedEffect(list.syncTarget?.provider, reload) {
        val kind = list.syncTarget?.provider
        val configuration = kind?.let { store.providerConfigurations[it] }
        if (kind == null || kind == ProviderKind.cloud || configuration?.enabled != true) {
            remoteLists = emptyList()
            remoteError = if (kind == null || kind == ProviderKind.cloud) null
            else context.getString(R.string.enable_and_configure_this_provider_first)
            return@LaunchedEffect
        }
        loadingRemote = true
        remoteError = null
        try {
            remoteLists = Providers.factory(kind, configuration).lists()
            if (remoteLists.isEmpty()) {
                remoteError = context.getString(R.string.no_shopping_lists_were_returned_by_x, kind.title)
            } else if (list.syncTarget?.remoteListID.isNullOrEmpty()) {
                val first = remoteLists.first()
                list = list.copy(syncTarget = list.syncTarget?.copy(remoteListID = first.id, remoteListName = first.name))
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            remoteLists = emptyList()
            remoteError = error.message
        } finally {
            loadingRemote = false
        }
    }

    fun save() {
        if (name.isEmpty()) return
        if (!isNew) {
            store.updateList(list)
            onDismiss()
            return
        }
        when (storage) {
            ListStorage.local -> {
                store.createList(name)
                onDismiss()
            }
            ListStorage.connected -> {
                store.createList(name, list.syncTarget)
                onDismiss()
            }
            ListStorage.cloud -> scope.launch {
                working = true
                try {
                    store.createCloudList(name)
                    onDismiss()
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    cloudFailure = context.getString(R.string.couldn_t_reach_shopping_list_cloud_please_try_again)
                } finally {
                    working = false
                }
            }
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        LazyColumn(modifier = Modifier.exposeTestTags(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                SheetToolbar(
                    title = stringResource(if (isNew) R.string.add_list else R.string.edit_list),
                    onCancel = onDismiss, working = working,
                    confirm = stringResource(R.string.save), confirmEnabled = canSave, confirmTag = "save-list-button",
                    onConfirm = ::save,
                )
            }
            item {
                OutlinedTextField(
                    value = list.name, onValueChange = { list = list.copy(name = it) },
                    label = { Text(stringResource(R.string.list_name)) }, singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).testTag("list-name-field"),
                )
            }
            if (isNew) {
                if (storageOptions.size > 1) {
                    item { SectionTitle(stringResource(R.string.stored_in)) }
                    item {
                        StoragePicker(storage, storageOptions) {
                            storage = it
                            if (it != ListStorage.connected) list = list.copy(syncTarget = null)
                            cloudFailure = null
                        }
                    }
                } else {
                    item { DetailRow(stringResource(R.string.stored_in), stringResource(storageTitle(storage))) }
                }
                if (storage == ListStorage.cloud) item { CloudFootnote { infoOpen = true } }
                cloudFailure?.let { item { Footnote(it, Modifier.testTag("list-cloud-error")) } }
            } else {
                item {
                    Column(Modifier.testTag("list-storage")) {
                        DetailRow(stringResource(R.string.stored_in), providerTitle(list.syncTarget?.provider))
                    }
                }
            }
            val showSynced = if (isNew) storage == ListStorage.connected else list.syncTarget?.provider != ProviderKind.cloud
            if (showSynced) {
                item { SectionTitle(stringResource(R.string.synced_list)) }
                item {
                    // Online has no lists on this phone, so a connected list can't be turned into one.
                    val providers = (if (store.storageMode != StorageMode.online || isNew) listOf<ProviderKind?>(null) else emptyList()) +
                        ProviderKind.connectable.filter {
                            store.providerConfigurations[it]?.enabled == true || list.syncTarget?.provider == it
                        }
                    ChoiceRow(
                        stringResource(R.string.provider), providers, list.syncTarget?.provider,
                        title = { it?.title ?: stringResource(R.string.none) }, tag = "list-provider-picker",
                    ) { provider ->
                        list = list.copy(syncTarget = provider?.let { SyncTarget(it, "", "") })
                    }
                }
                val target = list.syncTarget
                when {
                    target != null && remoteLists.isNotEmpty() -> item {
                        ChoiceRow(
                            stringResource(R.string.provider_list), remoteLists.map { it.id }, target.remoteListID,
                            title = { id -> remoteLists.firstOrNull { it.id == id }?.name ?: "" }, tag = "provider-list-picker",
                        ) { id ->
                            list = list.copy(
                                syncTarget = target.copy(remoteListID = id, remoteListName = remoteLists.firstOrNull { it.id == id }?.name ?: ""),
                            )
                        }
                    }
                    loadingRemote -> item {
                        ListItem(
                            headlineContent = { Text(stringResource(R.string.loading_provider_lists_ellipsis)) },
                            leadingContent = { CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) },
                        )
                    }
                    remoteError != null -> item {
                        Column(Modifier.padding(horizontal = 16.dp)) {
                            Text(remoteError ?: "", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                            TextButton(onClick = { reload += 1 }) { Text(stringResource(R.string.try_again)) }
                        }
                    }
                }
            }
            if (!isNew) {
                item {
                    TextButton(
                        onClick = {
                            store.deleteList(original)
                            onDismiss()
                        },
                        enabled = store.lists.size > 1,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 12.dp),
                    ) { Text(stringResource(R.string.delete_list), color = MaterialTheme.colorScheme.error) }
                }
            }
        }
    }
    if (infoOpen) CloudInfoSheet { infoOpen = false }
}

fun storageTitle(storage: ListStorage) = when (storage) {
    ListStorage.local -> R.string.on_this_iphone
    ListStorage.cloud -> R.string.shopping_list_cloud
    ListStorage.connected -> R.string.connected_service
}

@Composable
private fun providerTitle(provider: ProviderKind?): String =
    provider?.title ?: stringResource(R.string.on_this_iphone)

@Composable
fun SheetToolbar(
    title: String,
    onCancel: () -> Unit,
    confirm: String,
    confirmEnabled: Boolean,
    onConfirm: () -> Unit,
    working: Boolean = false,
    confirmTag: String = "sheet-confirm",
) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) }
        Text(
            title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        if (working) {
            CircularProgressIndicator(Modifier.padding(horizontal = 20.dp).size(20.dp), strokeWidth = 2.dp)
        } else {
            TextButton(onClick = onConfirm, enabled = confirmEnabled, modifier = Modifier.testTag(confirmTag)) { Text(confirm) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StoreEditor(store: AppStore, original: StoreDefinition, isNew: Boolean, onDismiss: () -> Unit) {
    var value by remember { mutableStateOf(original) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.exposeTestTags().padding(bottom = 24.dp)) {
            SheetToolbar(
                title = stringResource(if (isNew) R.string.add_store else R.string.edit_store),
                onCancel = onDismiss, confirm = stringResource(R.string.save), confirmEnabled = value.name.isNotBlank(),
                confirmTag = "save-store-button",
                onConfirm = {
                    if (isNew) store.createStore(value.name) else store.updateStore(value.copy(name = value.name.trim()))
                    onDismiss()
                },
            )
            OutlinedTextField(
                value = value.name, onValueChange = { value = value.copy(name = it) },
                label = { Text(stringResource(R.string.store_name)) }, singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).testTag("store-name-field"),
            )
            if (!isNew) {
                TextButton(
                    onClick = {
                        store.deleteStore(original)
                        onDismiss()
                    },
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 12.dp),
                ) { Text(stringResource(R.string.delete_store), color = MaterialTheme.colorScheme.error) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CustomBarcodeManager(store: AppStore, onDismiss: () -> Unit) {
    var barcode by remember { mutableStateOf("") }
    var label by remember { mutableStateOf("") }
    val canSave = barcode.filter(Char::isDigit).length in 8..14 && label.isNotBlank()
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        LazyColumn(modifier = Modifier.exposeTestTags(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.custom_barcodes), style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f).padding(start = 16.dp),
                    )
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.done)) }
                }
            }
            item { SectionTitle(stringResource(R.string.add_custom_barcode)) }
            item {
                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SettingsField(stringResource(R.string.barcode), barcode, "custom-barcode-field", KeyboardType.Number) { barcode = it }
                    SettingsField(stringResource(R.string.product_name), label, "custom-product-name-field", KeyboardType.Text) { label = it }
                    TextButton(
                        onClick = {
                            store.saveCustomBarcode(barcode, label)
                            barcode = ""
                            label = ""
                        },
                        enabled = canSave, modifier = Modifier.testTag("save-custom-barcode"),
                    ) { Text(stringResource(R.string.save_barcode)) }
                }
            }
            item { Footnote(stringResource(R.string.enter_an_ean_or_upc_barcode_containing_8_14_digits)) }
            if (store.customBarcodes.isNotEmpty()) {
                item { SectionTitle(stringResource(R.string.saved_barcodes)) }
                items(store.customBarcodes, key = { it.barcode }) { value ->
                    ListItem(
                        headlineContent = { Text(value.label) },
                        supportingContent = { Text(value.barcode) },
                        trailingContent = {
                            IconButton(onClick = { store.deleteCustomBarcode(value) }) { Icon(Icons.Filled.Delete, null) }
                        },
                    )
                }
            }
        }
    }
}

@Composable
fun ConfirmDialog(
    title: String,
    message: String,
    confirm: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(message) },
        confirmButton = {
            TextButton(onClick = {
                onDismiss()
                onConfirm()
            }) { Text(confirm, color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
fun SectionDivider() = HorizontalDivider(Modifier.padding(vertical = 4.dp))
