package ch.benn0r.shoppinglist.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.BakeryDining
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.Cake
import androidx.compose.material.icons.filled.Checkroom
import androidx.compose.material.icons.filled.ChildFriendly
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Coffee
import androidx.compose.material.icons.filled.DirectionsBike
import androidx.compose.material.icons.filled.EggAlt
import androidx.compose.material.icons.filled.Eco
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Fastfood
import androidx.compose.material.icons.filled.Grain
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Handyman
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Icecream
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.LocalBar
import androidx.compose.material.icons.filled.LocalDrink
import androidx.compose.material.icons.filled.LocalHospital
import androidx.compose.material.icons.filled.LunchDining
import androidx.compose.material.icons.filled.Pets
import androidx.compose.material.icons.filled.Power
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Redeem
import androidx.compose.material.icons.filled.SetMeal
import androidx.compose.material.icons.filled.ShoppingBasket
import androidx.compose.material.icons.filled.Shower
import androidx.compose.material.icons.filled.SportsSoccer
import androidx.compose.material.icons.filled.Spa
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material.icons.filled.WbTwilight
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import ch.benn0r.shoppinglist.catalog.GroceryCategory

// The Apple app's colours (ShoppingListApp.swift): its teal accent, mint and warm orange.
val ShoppingAccent = Color(0xFF0A8778)
val ShoppingMint = Color(0xFF7AD1AB)
val ShoppingWarm = Color(0xFFF59E59)

private val LightColors = lightColorScheme(
    primary = ShoppingAccent,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFCDEDE6),
    onPrimaryContainer = Color(0xFF00201B),
    secondary = Color(0xFF4A635D),
    tertiary = ShoppingWarm,
    secondaryContainer = Color(0xFFCDEDE6),
    onSecondaryContainer = Color(0xFF00201B),
    background = Color(0xFFF6F8F7),
    surface = Color(0xFFF6F8F7),
    onSurfaceVariant = Color(0xFF3F4946),
    surfaceVariant = Color(0xFFDBE5E1),
    outline = Color(0xFF6F7976),
    outlineVariant = Color(0xFFBFC9C5),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF1F5F3),
    surfaceContainer = Color(0xFFEBF0EE),
    surfaceContainerHigh = Color(0xFFE5EBE8),
    surfaceContainerHighest = Color(0xFFDFE5E2),
)

private val DarkColors = darkColorScheme(
    primary = ShoppingMint,
    onPrimary = Color(0xFF00382F),
    primaryContainer = Color(0xFF005046),
    onPrimaryContainer = Color(0xFFCDEDE6),
    secondary = Color(0xFFB1CCC4),
    secondaryContainer = Color(0xFF005046),
    onSecondaryContainer = Color(0xFFCDEDE6),
    tertiary = ShoppingWarm,
    background = Color(0xFF0F1513),
    surface = Color(0xFF0F1513),
    onSurfaceVariant = Color(0xFFBFC9C5),
    surfaceVariant = Color(0xFF3F4946),
    outline = Color(0xFF89938F),
    outlineVariant = Color(0xFF3F4946),
    surfaceContainerLowest = Color(0xFF0A0F0E),
    surfaceContainerLow = Color(0xFF171D1B),
    surfaceContainer = Color(0xFF1B211F),
    surfaceContainerHigh = Color(0xFF252B2A),
    surfaceContainerHighest = Color(0xFF303634),
)

/** The app's colours rather than the wallpaper's (dynamic colour), so it looks like the iPhone app. */
@Composable
fun ShoppingTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors, content = content)
}

val GroceryCategory.icon: ImageVector
    get() = when (this) {
        GroceryCategory.fruitsVegetables -> Icons.Filled.Eco
        GroceryCategory.bakery -> Icons.Filled.BakeryDining
        GroceryCategory.breakfast -> Icons.Filled.WbTwilight
        GroceryCategory.dairyEggs -> Icons.Filled.EggAlt
        GroceryCategory.cheese -> Icons.Filled.Restaurant
        GroceryCategory.meatPoultry -> Icons.Filled.LunchDining
        GroceryCategory.fishSeafood -> Icons.Filled.SetMeal
        GroceryCategory.deliConvenience -> Icons.Filled.Fastfood
        GroceryCategory.plantBased -> Icons.Filled.Spa
        GroceryCategory.pastaRiceGrains -> Icons.Filled.Grain
        GroceryCategory.cannedJarred -> Icons.Filled.Inventory2
        GroceryCategory.saucesCondiments -> Icons.Filled.WaterDrop
        GroceryCategory.bakingSpices -> Icons.Filled.Cake
        GroceryCategory.international -> Icons.Filled.Public
        GroceryCategory.snacksSweets -> Icons.Filled.Icecream
        GroceryCategory.coffeeTea -> Icons.Filled.Coffee
        GroceryCategory.beverages -> Icons.Filled.LocalDrink
        GroceryCategory.alcohol -> Icons.Filled.LocalBar
        GroceryCategory.frozenFoods -> Icons.Filled.Icecream
        GroceryCategory.householdCleaning -> Icons.Filled.CleaningServices
        GroceryCategory.paperStorage -> Icons.Filled.Archive
        GroceryCategory.bathroomSupplies -> Icons.Filled.Shower
        GroceryCategory.personalCare -> Icons.Filled.Face
        GroceryCategory.health -> Icons.Filled.LocalHospital
        GroceryCategory.baby -> Icons.Filled.ChildFriendly
        GroceryCategory.pets -> Icons.Filled.Pets
        GroceryCategory.kitchenHome -> Icons.Filled.Home
        GroceryCategory.seasonal -> Icons.Filled.Redeem
        GroceryCategory.checkout -> Icons.Filled.ShoppingBasket
        GroceryCategory.clothing -> Icons.Filled.Checkroom
        GroceryCategory.gardenDIY -> Icons.Filled.Handyman
        GroceryCategory.electronics -> Icons.Filled.Power
        GroceryCategory.officeSchool -> Icons.Filled.Edit
        GroceryCategory.toysGames -> Icons.Filled.Extension
        GroceryCategory.sportsOutdoor -> Icons.Filled.SportsSoccer
        GroceryCategory.carBike -> Icons.Filled.DirectionsBike
        GroceryCategory.booksMagazines -> Icons.Filled.Book
        GroceryCategory.other -> Icons.Filled.GridView
    }

private val Orange = Color(0xFFFF9500)
private val Yellow = Color(0xFFE0A800)
private val Red = Color(0xFFE5484D)
private val Cyan = Color(0xFF32ADE6)
private val Brown = Color(0xFFA2845E)
private val Purple = Color(0xFFAF52DE)
private val Indigo = Color(0xFF5856D6)
private val Blue = Color(0xFF007AFF)
private val Pink = Color(0xFFFF2D55)
private val Green = Color(0xFF34C759)
private val Teal = Color(0xFF30B0C7)
private val Mint = Color(0xFF00C7BE)
private val Gray = Color(0xFF8E8E93)

/** Category colours, as in the Apple app. */
val GroceryCategory.accent: Color
    get() = when (this) {
        GroceryCategory.fruitsVegetables, GroceryCategory.plantBased -> ShoppingAccent
        GroceryCategory.bakery, GroceryCategory.breakfast, GroceryCategory.bakingSpices -> Orange
        GroceryCategory.dairyEggs, GroceryCategory.cheese -> Yellow
        GroceryCategory.meatPoultry, GroceryCategory.deliConvenience, GroceryCategory.health -> Red
        GroceryCategory.fishSeafood, GroceryCategory.frozenFoods, GroceryCategory.beverages -> Cyan
        GroceryCategory.pastaRiceGrains, GroceryCategory.cannedJarred, GroceryCategory.saucesCondiments,
        GroceryCategory.coffeeTea, GroceryCategory.booksMagazines -> Brown
        GroceryCategory.international, GroceryCategory.snacksSweets, GroceryCategory.seasonal,
        GroceryCategory.officeSchool -> Purple
        GroceryCategory.alcohol, GroceryCategory.electronics -> Indigo
        GroceryCategory.householdCleaning, GroceryCategory.paperStorage,
        GroceryCategory.bathroomSupplies -> Blue
        GroceryCategory.personalCare -> Pink
        GroceryCategory.baby -> ShoppingMint
        GroceryCategory.pets, GroceryCategory.toysGames -> Orange
        GroceryCategory.clothing -> Teal
        GroceryCategory.gardenDIY -> Green
        GroceryCategory.sportsOutdoor -> Mint
        GroceryCategory.carBike -> Gray
        GroceryCategory.kitchenHome, GroceryCategory.checkout, GroceryCategory.other -> Gray
    }

/** Lets Maestro find elements by their test tags (as resource IDs); each sheet and dialog is a window
 * of its own and needs it too. */
fun Modifier.exposeTestTags(): Modifier = semantics { testTagsAsResourceId = true }

internal val supportsDynamicColor = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
