package ch.benn0r.shoppinglist

import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import ch.benn0r.shoppinglist.data.AppStore
import ch.benn0r.shoppinglist.data.CloudConfiguration
import ch.benn0r.shoppinglist.data.EncryptedCredentialVault
import ch.benn0r.shoppinglist.data.InviteLink
import ch.benn0r.shoppinglist.data.MemoryCredentialVault
import ch.benn0r.shoppinglist.data.ProductLookup
import ch.benn0r.shoppinglist.data.ProductMetadataCache
import ch.benn0r.shoppinglist.model.AppLanguage
import ch.benn0r.shoppinglist.ui.IntroOverlay
import ch.benn0r.shoppinglist.ui.JoinHouseholdSheet
import ch.benn0r.shoppinglist.ui.ModeChoiceScreen
import ch.benn0r.shoppinglist.ui.SettingsScreen
import ch.benn0r.shoppinglist.ui.ShoppingListScreen
import ch.benn0r.shoppinglist.ui.ShoppingScreen
import ch.benn0r.shoppinglist.ui.ShoppingTheme
import ch.benn0r.shoppinglist.ui.exposeTestTags
import kotlinx.coroutines.MainScope
import java.io.File

class ShoppingListApplication : Application() {
    lateinit var store: AppStore
        private set
    lateinit var lookup: ProductLookup
        private set

    /** Built on first use, so debug launch options (demo data, test server) apply first. */
    fun setUp(demo: Boolean = false) {
        if (::store.isInitialized) return
        lookup = ProductLookup(ProductMetadataCache(File(cacheDir, "product-metadata.json")))
        store = AppStore(
            storageFile = File(filesDir, if (demo) "demo.json" else "shopping-list.json"),
            vault = if (demo) MemoryCredentialVault() else EncryptedCredentialVault(this),
            scope = MainScope(),
            lookup = lookup,
            defaultListName = { getString(R.string.groceries) },
            isDemo = demo,
        )
        if (demo) Demo.seed(store, this)
    }
}

val Context.app: ShoppingListApplication get() = applicationContext as ShoppingListApplication

class MainActivity : AppCompatActivity() {
    private var pendingInvite by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The intro starts exactly where the start screen ends: drop it at once instead of the
        // system cross-fade, which would dim the icon for a moment.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) splashScreen.setOnExitAnimationListener { it.remove() }
        enableEdgeToEdge()
        if (BuildConfig.DEBUG) DebugOptions.apply(intent)
        app.setUp(demo = DebugOptions.demo)
        val store = app.store
        handle(intent)
        setContent {
            ShoppingTheme {
                Box(Modifier.exposeTestTags()) {
                    AppRoot(store, pendingInvite) { pendingInvite = null }
                    // Once per fresh start (not after rotation); demo screenshots skip it.
                    var intro by rememberSaveable { mutableStateOf(!DebugOptions.demo) }
                    if (intro) IntroOverlay { intro = false }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    /** Invite links: https://<cloud server>/app/invite/<token> or shoppinglist://invite/<token>. */
    private fun handle(intent: Intent?) {
        val url = intent?.data?.toString() ?: return
        InviteLink.token(url)?.let { pendingInvite = it }
    }

    override fun onStop() {
        super.onStop()
        app.store.flushInBackground()
    }
}

/** Applies the app language chosen in Settings (Automatic follows the system). */
fun applyAppLanguage(language: AppLanguage) {
    val locales = if (language == AppLanguage.automatic) {
        LocaleListCompat.getEmptyLocaleList()
    } else {
        LocaleListCompat.forLanguageTags(language.tag)
    }
    if (AppCompatDelegate.getApplicationLocales() != locales) AppCompatDelegate.setApplicationLocales(locales)
}

@Composable
private fun AppRoot(store: AppStore, invite: String?, onInviteHandled: () -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(DebugOptions.initialTab) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val state by lifecycle.currentStateAsState()
    val active = state.isAtLeast(Lifecycle.State.STARTED)

    LaunchedEffect(store.appLanguage) { applyAppLanguage(store.appLanguage) }
    // Sync when the app comes to the foreground.
    LaunchedEffect(active) { if (active) store.backgroundSync() }
    // Server events while the app is visible: opened on start, closed in the background and reopened
    // when the servers or keys change.
    LaunchedEffect(store.liveUpdateKey(active)) { if (active) store.runLiveUpdates() }

    if (store.needsModeChoice) {
        ModeChoiceScreen(store)
        return
    }
    Scaffold(
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = tab == 0, onClick = { tab = 0 },
                    icon = { Icon(Icons.AutoMirrored.Filled.FormatListBulleted, null) },
                    label = { Text(stringResource(R.string.shopping_list)) },
                    modifier = Modifier.testTag("tab-list"),
                )
                NavigationBarItem(
                    selected = tab == 1, onClick = { tab = 1 },
                    icon = { Icon(Icons.Filled.ShoppingCart, null) },
                    label = { Text(stringResource(R.string.shopping)) },
                    modifier = Modifier.testTag("tab-shopping"),
                )
                NavigationBarItem(
                    selected = tab == 2, onClick = { tab = 2 },
                    icon = { Icon(Icons.Filled.Settings, null) },
                    label = { Text(stringResource(R.string.settings)) },
                    modifier = Modifier.testTag("tab-settings"),
                )
            }
        },
    ) { padding ->
        // Only the tab bar's height: each screen's top bar handles the status bar itself.
        val modifier = Modifier.padding(bottom = padding.calculateBottomPadding())
        when (tab) {
            0 -> ShoppingListScreen(store, modifier)
            1 -> ShoppingScreen(store, modifier)
            else -> SettingsScreen(store, modifier)
        }
    }
    if (invite != null) JoinHouseholdSheet(store, invite, onInviteHandled)
}

/** Debug-only launch options for end-to-end tests and screenshots (Maestro passes them as extras). */
object DebugOptions {
    var demo = false
        private set
    var demoScreen = "list"
        private set

    val initialTab: Int
        get() = if (!demo) 0 else when (demoScreen) {
            "shopping" -> 1
            "settings" -> 2
            else -> 0
        }

    fun apply(intent: Intent?) {
        val extras = intent?.extras ?: return
        fun value(key: String) = extras.get(key)?.toString()
        demo = value("demo") in setOf("true", "1", "yes")
        value("demoScreen")?.let { demoScreen = it }
        value("cloudServerURL")?.let { CloudConfiguration.serverURLOverride = it }
        CloudConfiguration.usesMockGoogleSignIn = value("mockGoogleSignIn") in setOf("true", "1", "yes")
    }
}
