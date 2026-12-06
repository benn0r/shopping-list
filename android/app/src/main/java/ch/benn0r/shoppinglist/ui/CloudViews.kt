package ch.benn0r.shoppinglist.ui

import android.content.Context
import android.content.Intent
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Login
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import ch.benn0r.shoppinglist.BuildConfig
import ch.benn0r.shoppinglist.R
import ch.benn0r.shoppinglist.data.AppStore
import ch.benn0r.shoppinglist.data.CloudConfiguration
import ch.benn0r.shoppinglist.data.GoogleSignInCredential
import ch.benn0r.shoppinglist.data.Household
import ch.benn0r.shoppinglist.data.HouseholdRole
import ch.benn0r.shoppinglist.data.InviteDetails
import ch.benn0r.shoppinglist.data.OnlyHouseholdException
import ch.benn0r.shoppinglist.data.ProviderError
import ch.benn0r.shoppinglist.model.ProviderKind
import ch.benn0r.shoppinglist.model.StorageMode
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

private data class CloudPerk(val icon: ImageVector, val title: Int, val detail: Int)

/** The perks of going online, shown on the welcome screen and in the Cloud info sheet. */
private val perks = listOf(
    CloudPerk(Icons.Filled.Groups, R.string.share_with_family, R.string.shop_together_from_the_same_lists),
    CloudPerk(Icons.Filled.CloudUpload, R.string.backup_to_cloud, R.string.your_lists_are_safe_and_on_all_your_devices),
    CloudPerk(Icons.Filled.Hub, R.string.mcp, R.string.let_ai_assistants_read_and_update_your_lists),
)

class SignInException(message: String) : Exception(message)

/** Google sign-in through Credential Manager; the ID token is for the Cloud server's OAuth client. */
suspend fun signInWithGoogle(context: Context): GoogleSignInCredential {
    if (CloudConfiguration.usesMockGoogleSignIn) return CloudConfiguration.mockCredential
    val clientID = BuildConfig.GOOGLE_WEB_CLIENT_ID
    if (clientID.isEmpty()) throw SignInException(context.getString(R.string.google_sign_in_is_not_set_up_in_this_build))
    val option = GetGoogleIdOption.Builder()
        .setServerClientId(clientID)
        .setFilterByAuthorizedAccounts(false)
        .setAutoSelectEnabled(true)
        .build()
    val result = CredentialManager.create(context)
        .getCredential(context, GetCredentialRequest.Builder().addCredentialOption(option).build())
    val credential = result.credential
    if (credential !is CustomCredential || credential.type != GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
        throw SignInException(context.getString(R.string.google_sign_in_did_not_return_a_usable_account))
    }
    val google = GoogleIdTokenCredential.createFrom(credential.data)
    return GoogleSignInCredential(google.id, google.idToken, google.givenName, google.familyName)
}

/** "Continue with Google": signs in to Cloud and then runs [onSignedIn]. */
@Composable
fun GoogleContinueButton(
    store: AppStore,
    working: Boolean,
    setWorking: (Boolean) -> Unit,
    setFailure: (String?) -> Unit,
    /** Owned by the caller: this button leaves the screen once signed in, which would cancel
     * [onSignedIn] (moving the lists to Cloud) half way. */
    scope: CoroutineScope = rememberCoroutineScope(),
    onSignedIn: suspend () -> Unit,
) {
    val context = LocalContext.current
    Button(
        onClick = {
            scope.launch {
                setWorking(true)
                setFailure(null)
                try {
                    val credential = signInWithGoogle(context)
                    try {
                        store.signInToCloud(credential)
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        setFailure(context.getString(R.string.couldn_t_sign_in_to_shopping_list_cloud_please_try_again))
                        return@launch
                    }
                    onSignedIn()
                } catch (_: GetCredentialCancellationException) {
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    setFailure(error.message)
                } finally {
                    setWorking(false)
                }
            }
        },
        enabled = !working,
        shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.onSurface,
            contentColor = MaterialTheme.colorScheme.surface,
        ),
        modifier = Modifier.fillMaxWidth().height(50.dp).testTag("continue-with-google"),
    ) {
        Icon(Icons.AutoMirrored.Filled.Login, null)
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.continue_with_google), fontWeight = FontWeight.SemiBold)
    }
}

/** Signs in with Google if needed, then moves the local lists to Cloud. */
@Composable
fun GoOnlineButton(store: AppStore, working: Boolean, setWorking: (Boolean) -> Unit, setFailure: (String?) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    suspend fun goOnline() {
        setFailure(null)
        try {
            store.goOnline()
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            setFailure(context.getString(R.string.couldn_t_move_your_lists_to_shopping_list_cloud_please_try_a))
        }
    }
    if (store.isCloudSignedIn) {
        Button(
            onClick = {
                scope.launch {
                    setWorking(true)
                    goOnline()
                    setWorking(false)
                }
            },
            enabled = !working,
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(containerColor = ShoppingAccent),
            modifier = Modifier.fillMaxWidth().height(50.dp).testTag("go-online"),
        ) {
            if (working) {
                CircularProgressIndicator(Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
            } else {
                Text(stringResource(R.string.go_online), fontWeight = FontWeight.SemiBold)
            }
        }
    } else {
        GoogleContinueButton(store, working, setWorking, setFailure, scope) { goOnline() }
    }
}

@Composable
fun CloudFootnote(showInfo: () -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
        Text(
            stringResource(R.string.your_lists_are_stored_on_our_server_so_they_can_sync_you_can),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            stringResource(R.string.about_shopping_list_cloud), style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold, color = ShoppingAccent,
            modifier = Modifier.padding(top = 4.dp).clickable(onClick = showInfo).testTag("cloud-info-button"),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CloudInfoSheet(onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.exposeTestTags().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.shopping_list_cloud), style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f).padding(start = 16.dp),
                )
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.done)) }
            }
            SectionTitle(stringResource(R.string.features))
            for (perk in perks) {
                ListItem(
                    headlineContent = { Text(stringResource(perk.title)) },
                    supportingContent = { Text(stringResource(perk.detail)) },
                    leadingContent = { Icon(perk.icon, null, tint = ShoppingAccent) },
                )
            }
            ListItem(
                headlineContent = { Text(stringResource(R.string.generated_icons_for_every_item)) },
                leadingContent = { Icon(Icons.Filled.AutoAwesome, null, tint = ShoppingAccent) },
            )
            SectionTitle(stringResource(R.string.what_is_stored))
            InfoText(stringResource(R.string.your_lists_and_their_items_and_the_name_of_your_google_accou))
            InfoText(stringResource(R.string.bring_and_mealie_lists_stay_with_those_services_in_offline_m))
            SectionTitle(stringResource(R.string.your_control))
            InfoText(stringResource(R.string.sign_out_or_delete_your_account_in_settings_at_any_time_both))
            InfoText(stringResource(R.string.shopping_list_cloud_is_free_fair_use_limits_apply_to_generat))
        }
    }
}

@Composable
private fun InfoText(text: String) {
    Text(text, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp), style = MaterialTheme.typography.bodyMedium)
}

/** Choice of where a new list is stored, limited to what the current mode allows. */
@Composable
fun StoragePicker(selection: ListStorage, options: List<ListStorage>, onSelect: (ListStorage) -> Unit) {
    Column {
        for (option in options) {
            val selected = option == selection
            val (icon, subtitle, tag) = when (option) {
                ListStorage.local -> Triple(Icons.Filled.PhoneAndroid, R.string.private_and_works_offline, "storage-local")
                ListStorage.cloud -> Triple(Icons.Filled.Cloud, R.string.shared_backed_up_and_available_through_mcp, "storage-cloud")
                ListStorage.connected -> Triple(Icons.Filled.Link, R.string.bring_mealie_or_your_own_server, "storage-connected")
            }
            ListItem(
                headlineContent = { Text(stringResource(storageTitle(option))) },
                supportingContent = { Text(stringResource(subtitle)) },
                leadingContent = {
                    Box(
                        Modifier.size(34.dp).background(
                            if (selected) ShoppingAccent else ShoppingAccent.copy(alpha = 0.12f), RoundedCornerShape(9.dp),
                        ),
                        contentAlignment = Alignment.Center,
                    ) { Icon(icon, null, tint = if (selected) Color.White else ShoppingAccent) }
                },
                trailingContent = { if (selected) Icon(Icons.Filled.Check, null, tint = ShoppingAccent) },
                modifier = Modifier.clickable { onSelect(option) }.testTag(tag),
            )
        }
    }
}

/** Settings section: the Cloud account when online, or the way to go online when offline. */
fun LazyListScope.cloudAccountSection(store: AppStore) {
    item(key = "cloud-account") {
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        var working by remember { mutableStateOf(false) }
        var failure by remember { mutableStateOf<String?>(null) }
        var confirmSignOut by remember { mutableStateOf(false) }
        var confirmDelete by remember { mutableStateOf(false) }
        var infoOpen by remember { mutableStateOf(false) }
        val account = store.cloudAccount
        Column {
            SectionTitle(stringResource(R.string.shopping_list_cloud))
            if (account != null && store.isCloudSignedIn && store.storageMode == StorageMode.online) {
                Column(Modifier.testTag("cloud-account-name")) {
                    DetailRow(stringResource(R.string.signed_in_as), account.name ?: stringResource(R.string.google_account))
                }
                DetailRow(
                    stringResource(R.string.lists_in_cloud),
                    "${store.lists.count { it.syncTarget?.provider == ProviderKind.cloud }}",
                )
                ListItem(
                    headlineContent = { Text(stringResource(R.string.sign_out), color = ShoppingAccent) },
                    modifier = Modifier.clickable { confirmSignOut = true }.testTag("cloud-sign-out"),
                )
                ListItem(
                    headlineContent = { Text(stringResource(R.string.delete_account), color = MaterialTheme.colorScheme.error) },
                    modifier = Modifier.clickable(enabled = !working) { confirmDelete = true }.testTag("cloud-delete-account"),
                )
            } else {
                Column(Modifier.testTag("storage-mode")) {
                    DetailRow(stringResource(R.string.mode), stringResource(R.string.offline))
                }
                Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    GoOnlineButton(store, working, { working = it }, { failure = it })
                }
            }
            ListItem(
                headlineContent = { Text(stringResource(R.string.about_shopping_list_cloud), color = ShoppingAccent) },
                modifier = Modifier.clickable { infoOpen = true },
            )
            failure?.let { Footnote(it) }
            if (store.storageMode != StorageMode.online) {
                Footnote(stringResource(R.string.go_online_to_share_with_family_back_up_to_cloud_and_use_mcp))
            }
        }
        if (confirmSignOut) {
            ConfirmDialog(
                stringResource(R.string.sign_out_of_shopping_list_cloud),
                stringResource(R.string.the_app_switches_to_offline_your_lists_stay_on_this_iphone_a),
                stringResource(R.string.sign_out), onConfirm = { store.signOutOfCloud() },
            ) { confirmSignOut = false }
        }
        if (confirmDelete) {
            ConfirmDialog(
                stringResource(R.string.delete_your_cloud_account),
                stringResource(R.string.this_permanently_deletes_your_lists_from_our_server_and_swit),
                stringResource(R.string.delete_account),
                onConfirm = {
                    scope.launch {
                        working = true
                        try {
                            store.deleteCloudAccount()
                        } catch (error: CancellationException) {
                            throw error
                        } catch (_: Exception) {
                            failure = context.getString(R.string.couldn_t_delete_your_account_please_try_again)
                        } finally {
                            working = false
                        }
                    }
                },
            ) { confirmDelete = false }
        }
        if (infoOpen) CloudInfoSheet { infoOpen = false }
    }
}

/** Settings section for sharing: the household's members, invitations, leaving and switching. */
fun LazyListScope.householdSection(store: AppStore) {
    item(key = "household") {
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        var working by remember { mutableStateOf(false) }
        var failure by remember { mutableStateOf<String?>(null) }
        var removing by remember { mutableStateOf<Household.Member?>(null) }
        var confirmLeave by remember { mutableStateOf(false) }
        var switchOpen by remember { mutableStateOf(false) }

        fun run(action: suspend () -> Unit) = scope.launch {
            working = true
            failure = null
            try {
                action()
            } catch (error: CancellationException) {
                throw error
            } catch (error: OnlyHouseholdException) {
                failure = context.getString(R.string.this_is_your_only_household_so_you_can_t_leave_it)
            } catch (_: Exception) {
                failure = context.getString(R.string.couldn_t_reach_shopping_list_cloud_please_try_again)
            } finally {
                working = false
            }
        }

        LaunchedEffect(store.providerConfigurations[ProviderKind.cloud]?.secret) {
            working = true
            try {
                store.refreshHousehold()
                failure = null
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                failure = context.getString(R.string.couldn_t_load_your_household_please_try_again)
            } finally {
                working = false
            }
        }

        Column {
            SectionTitle(stringResource(R.string.share_with_family))
            val household = store.household
            if (household != null) {
                Column(Modifier.testTag("household-name")) { DetailRow(stringResource(R.string.household), household.name) }
                for (member in household.members) {
                    ListItem(
                        headlineContent = { Text(memberName(context, member)) },
                        supportingContent = {
                            Text(stringResource(if (member.role == HouseholdRole.owner) R.string.owner else R.string.member))
                        },
                        leadingContent = { Icon(Icons.Filled.AccountCircle, null, tint = ShoppingAccent.copy(alpha = 0.8f)) },
                        trailingContent = {
                            if (household.isOwner && member.you != true) {
                                TextButton(onClick = { removing = member }, modifier = Modifier.testTag("remove-member-${member.id}")) {
                                    Text(stringResource(R.string.remove), color = MaterialTheme.colorScheme.error)
                                }
                            }
                        },
                        modifier = Modifier.testTag("household-member"),
                    )
                }
                if (household.isOwner) {
                    ListItem(
                        headlineContent = { Text(stringResource(R.string.invite_someone), color = ShoppingAccent) },
                        leadingContent = { Icon(Icons.Filled.PersonAdd, null, tint = ShoppingAccent) },
                        modifier = Modifier.clickable(enabled = !working) {
                            run {
                                val url = store.createInvite()
                                shareInvite(context, url)
                            }
                        }.testTag("invite-member"),
                    )
                    val pending = household.pendingInvites ?: 0
                    if (pending > 0) {
                        ListItem(
                            headlineContent = {
                                Text(stringResource(R.string.revoke_open_invitations_n, pending), color = MaterialTheme.colorScheme.error)
                            },
                            modifier = Modifier.clickable { run { store.revokeInvites() } }.testTag("revoke-invites"),
                        )
                    }
                }
                if (store.households.size > 1) {
                    ChoiceRow(
                        stringResource(R.string.switch_household), store.households.map { it.id }, household.id,
                        title = { id -> store.households.firstOrNull { it.id == id }?.name ?: "" }, tag = "switch-household",
                    ) { id -> if (id != household.id) run { store.switchHousehold(id) } }
                    ListItem(
                        headlineContent = { Text(stringResource(R.string.leave_household), color = MaterialTheme.colorScheme.error) },
                        modifier = Modifier.clickable(enabled = !working) { confirmLeave = true }.testTag("leave-household"),
                    )
                }
            } else if (working) {
                CircularProgressIndicator(Modifier.padding(16.dp).size(24.dp), strokeWidth = 2.dp)
            }
            failure?.let { Footnote(it) }
            Footnote(stringResource(R.string.everyone_in_your_household_sees_and_edits_the_same_cloud_lis))
        }
        removing?.let { member ->
            ConfirmDialog(
                stringResource(R.string.remove_this_member),
                stringResource(R.string.they_lose_access_to_this_household_s_lists_their_own_lists_s),
                stringResource(R.string.remove_x, memberName(context, member)),
                onConfirm = { run { store.removeMember(member) } },
            ) { removing = null }
        }
        if (confirmLeave) {
            ConfirmDialog(
                stringResource(R.string.leave_this_household),
                stringResource(R.string.its_lists_disappear_from_this_iphone_and_you_switch_to_your),
                stringResource(R.string.leave_household), onConfirm = { run { store.leaveHousehold() } },
            ) { confirmLeave = false }
        }
    }
}

private fun memberName(context: Context, member: Household.Member): String {
    val name = member.name ?: context.getString(R.string.google_account)
    return if (member.you == true) context.getString(R.string.x_you, name) else name
}

/** The system share sheet with the invitation message and link. */
fun shareInvite(context: Context, url: String) {
    val text = "${context.getString(R.string.join_my_shopping_list_in_shopping_list)} $url"
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

/** Shown on first launch: offline or online. */
@Composable
fun ModeChoiceScreen(store: AppStore) {
    // Someone already signed in most likely wants to stay online.
    var choice by remember { mutableStateOf(if (store.isCloudSignedIn || store.isDemo) StorageMode.online else null) }
    var working by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    var infoOpen by remember { mutableStateOf(false) }
    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).statusBarsPadding()
                    .padding(horizontal = 20.dp).padding(top = 32.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(22.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        Modifier.size(64.dp).background(
                            Brush.linearGradient(listOf(ShoppingAccent, ShoppingMint)), RoundedCornerShape(16.dp),
                        ),
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Filled.ShoppingCart, null, tint = Color.White, modifier = Modifier.size(32.dp)) }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        stringResource(R.string.welcome_to_shopping_list),
                        style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold,
                    )
                    Text(
                        stringResource(R.string.how_do_you_want_to_use_the_app_you_can_change_this_later_in),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                StorageOptionCard(
                    Icons.Filled.Cloud, stringResource(R.string.online),
                    stringResource(R.string.shopping_list_cloud_with_your_google_account),
                    badge = stringResource(R.string.free), selected = choice == StorageMode.online, tag = "mode-online",
                    onClick = { choice = StorageMode.online },
                ) {
                    Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        for (perk in perks) {
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Icon(perk.icon, null, tint = ShoppingAccent, modifier = Modifier.size(20.dp))
                                Column {
                                    Text(stringResource(perk.title), fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
                                    Text(
                                        stringResource(perk.detail), style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
                StorageOptionCard(
                    Icons.Filled.PhoneAndroid, stringResource(R.string.offline),
                    stringResource(R.string.your_lists_stay_on_this_iphone_no_account_needed),
                    selected = choice == StorageMode.offline, tag = "mode-offline",
                    onClick = { choice = StorageMode.offline },
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Filled.Link, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
                    Text(
                        stringResource(R.string.bring_and_mealie_lists_work_in_both_modes),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Surface(tonalElevation = 3.dp) {
                Column(
                    Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp).animateContentSize(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (choice == StorageMode.online) {
                        GoOnlineButton(store, working, { working = it }, { failure = it })
                        failure?.let {
                            Text(
                                it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.testTag("mode-error"),
                            )
                        }
                        Text(
                            stringResource(R.string.your_lists_on_this_iphone_move_to_shopping_list_cloud),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            stringResource(R.string.about_shopping_list_cloud), style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold, color = ShoppingAccent,
                            modifier = Modifier.clickable { infoOpen = true }.testTag("cloud-info-button"),
                        )
                    } else {
                        Button(
                            onClick = { store.chooseOffline() },
                            enabled = choice != null,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = ShoppingAccent),
                            modifier = Modifier.fillMaxWidth().height(50.dp).testTag("mode-continue"),
                        ) { Text(stringResource(R.string.continue_), fontWeight = FontWeight.SemiBold) }
                    }
                }
            }
        }
    }
    if (infoOpen) CloudInfoSheet { infoOpen = false }
}

@Composable
private fun StorageOptionCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    selected: Boolean,
    tag: String,
    badge: String? = null,
    onClick: () -> Unit,
    details: @Composable () -> Unit = {},
) {
    val shape = RoundedCornerShape(22.dp)
    Surface(
        shape = shape,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            if (selected) 2.dp else 1.dp,
            if (selected) ShoppingAccent else MaterialTheme.colorScheme.outlineVariant,
        ),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).testTag(tag),
    ) {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(
                Modifier.size(40.dp).background(
                    if (selected) ShoppingAccent else ShoppingAccent.copy(alpha = 0.12f), RoundedCornerShape(12.dp),
                ),
                contentAlignment = Alignment.Center,
            ) { Icon(icon, null, tint = if (selected) Color.White else ShoppingAccent) }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(title, style = MaterialTheme.typography.titleMedium)
                    badge?.let {
                        Text(
                            it, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = ShoppingAccent,
                            modifier = Modifier.background(ShoppingAccent.copy(alpha = 0.14f), RoundedCornerShape(50))
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                details()
            }
            Icon(
                if (selected) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked, null,
                tint = if (selected) ShoppingAccent else MaterialTheme.colorScheme.outline,
            )
        }
    }
}

/** Opened from an invite link: joins the household after confirming, going online first if needed. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JoinHouseholdSheet(store: AppStore, invite: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var working by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    var joined by remember { mutableStateOf<String?>(null) }
    var details by remember { mutableStateOf<InviteDetails?>(null) }
    // The household's name, once signed in; "Join a shared household?" until then.
    LaunchedEffect(store.isCloudSignedIn) {
        if (store.isCloudSignedIn && details == null) details = runCatching { store.lookUpInvite(invite) }.getOrNull()
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.exposeTestTags().padding(horizontal = 24.dp).padding(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Icon(
                if (joined == null) Icons.Filled.Groups else Icons.Filled.CheckCircle, null,
                tint = ShoppingAccent, modifier = Modifier.size(44.dp),
            )
            val name = joined
            if (name != null) {
                Text(
                    stringResource(R.string.you_joined_x, name), style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold, modifier = Modifier.testTag("joined-household"),
                )
                Text(
                    stringResource(R.string.its_lists_are_now_on_this_iphone_you_can_switch_households_i),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(onClick = onDismiss, colors = ButtonDefaults.buttonColors(containerColor = ShoppingAccent)) {
                    Text(stringResource(R.string.done))
                }
            } else {
                Text(
                    details?.let { stringResource(R.string.join_x, it.household.name) }
                        ?: stringResource(R.string.join_a_shared_household),
                    style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
                    modifier = Modifier.testTag("join-title"),
                )
                Text(
                    stringResource(R.string.you_were_invited_to_share_shopping_lists_after_joining_this),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (store.isCloudSignedIn && store.storageMode == StorageMode.online) {
                    Button(
                        onClick = {
                            scope.launch {
                                working = true
                                failure = null
                                try {
                                    joined = store.acceptInvite(invite)
                                } catch (error: CancellationException) {
                                    throw error
                                } catch (error: ProviderError.RequestFailed) {
                                    failure = context.getString(
                                        if (error.status == 404) R.string.this_invitation_has_expired_or_was_already_used
                                        else R.string.couldn_t_reach_shopping_list_cloud_please_try_again,
                                    )
                                } catch (_: Exception) {
                                    failure = context.getString(R.string.couldn_t_reach_shopping_list_cloud_please_try_again)
                                } finally {
                                    working = false
                                }
                            }
                        },
                        enabled = !working,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = ShoppingAccent),
                        modifier = Modifier.fillMaxWidth().height(50.dp).testTag("join-household"),
                    ) {
                        if (working) {
                            CircularProgressIndicator(Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
                        } else {
                            Text(stringResource(R.string.join_household), fontWeight = FontWeight.SemiBold)
                        }
                    }
                } else {
                    Text(
                        stringResource(R.string.sharing_needs_shopping_list_cloud_your_lists_on_this_iphone),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    GoOnlineButton(store, working, { working = it }, { failure = it })
                }
            }
            failure?.let {
                Text(
                    it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.testTag("join-error"),
                )
            }
        }
    }
}
