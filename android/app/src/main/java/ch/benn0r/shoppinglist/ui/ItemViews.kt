package ch.benn0r.shoppinglist.ui

import android.graphics.BitmapFactory
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ch.benn0r.shoppinglist.R
import ch.benn0r.shoppinglist.catalog.GroceryCategory
import ch.benn0r.shoppinglist.catalog.GroceryCategoryCatalog
import ch.benn0r.shoppinglist.catalog.GroceryIconCatalog
import ch.benn0r.shoppinglist.model.ListViewMode
import ch.benn0r.shoppinglist.model.ShoppingItem
import coil3.compose.AsyncImage
import coil3.compose.SubcomposeAsyncImage
import java.text.DecimalFormat
import java.util.concurrent.ConcurrentHashMap

/** Three tiles per row; list rows and headers take the whole row. */
const val GRID_COLUMNS = 3

/**
 * Items grouped by aisle (or sorted by it), as tiles or rows, inside a lazy grid. Each tile or row is
 * keyed by its item, so an item whose category arrives later glides from Other to its section.
 * [key] separates several collections in one grid (the shopping trip's open and bought items).
 */
fun LazyGridScope.itemCollection(
    items: List<ShoppingItem>,
    mode: ListViewMode,
    showCategoryLabels: Boolean,
    key: String = "items",
    /** With one-tap shopping, holding an item offers its details, since a tap checks it off. */
    details: ((ShoppingItem) -> Unit)? = null,
    action: (ShoppingItem) -> Unit,
) {
    val categorized = items.map { it to GroceryCategoryCatalog.category(it) }
    if (showCategoryLabels) {
        val sections = categorized.groupBy({ it.second }, { it.first })
        for (category in GroceryCategory.entries) {
            val values = sections[category] ?: continue
            item(key = "$key-header-${category.key}", span = { GridItemSpan(maxLineSpan) }) {
                CategoryHeader(category, values.size, Modifier.animateItem())
            }
            itemCells(values, mode, key, details, action)
        }
    } else {
        val sorted = categorized.withIndex()
            .sortedWith(compareBy({ it.value.second.ordinal }, { it.index }))
            .map { it.value.first }
        itemCells(sorted, mode, key, details, action)
    }
}

private fun LazyGridScope.itemCells(
    values: List<ShoppingItem>,
    mode: ListViewMode,
    key: String,
    details: ((ShoppingItem) -> Unit)?,
    action: (ShoppingItem) -> Unit,
) {
    items(
        count = values.size,
        key = { "$key-${values[it].id}" },
        span = { if (mode == ListViewMode.tiles) GridItemSpan(1) else GridItemSpan(maxLineSpan) },
    ) { index ->
        val item = values[index]
        ItemCell(item, details, action, Modifier.animateItem()) {
            if (mode == ListViewMode.tiles) ItemTile(item) else ItemRow(item)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ItemCell(
    item: ShoppingItem,
    details: ((ShoppingItem) -> Unit)?,
    action: (ShoppingItem) -> Unit,
    modifier: Modifier,
    content: @Composable () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    Box(modifier) {
        Box(
            Modifier
                .clip(RoundedCornerShape(16.dp))
                .combinedClickable(
                    onClick = { action(item) },
                    onLongClick = details?.let { { menuOpen = true } },
                )
                .testTag("item-${item.label}"),
        ) { content() }
        if (details != null) {
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.details)) },
                    leadingIcon = { Icon(Icons.Outlined.Info, null) },
                    onClick = {
                        menuOpen = false
                        details(item)
                    },
                )
            }
        }
    }
}

@Composable
fun CategoryHeader(category: GroceryCategory, count: Int, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().padding(top = 14.dp, bottom = 8.dp).semantics { heading() },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            Modifier.size(26.dp).background(category.accent.copy(alpha = 0.12f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(category.icon, null, tint = category.accent, modifier = Modifier.size(15.dp))
        }
        Text(
            stringResource(category.title), style = MaterialTheme.typography.titleMedium,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        Text(
            "$count",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .background(MaterialTheme.colorScheme.surfaceVariant, CircleShape)
                .padding(horizontal = 7.dp, vertical = 2.dp),
        )
        Box(Modifier.weight(1f).height(1.dp).background(category.accent.copy(alpha = 0.18f)))
    }
}

@Composable
private fun ItemRow(item: ShoppingItem) {
    Column {
        Row(
            Modifier.fillMaxWidth().padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ItemImage(item, 36.dp)
            Column(Modifier.weight(1f)) {
                Text(amount(item) + item.label, style = MaterialTheme.typography.bodyLarge, maxLines = 2)
                (item.brand ?: item.barcode)?.let {
                    Text(
                        it, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                    )
                }
            }
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight, null,
                tint = MaterialTheme.colorScheme.outline, modifier = Modifier.size(18.dp),
            )
        }
        HorizontalDivider(Modifier.padding(start = 48.dp), color = MaterialTheme.colorScheme.outlineVariant)
    }
}

@Composable
private fun ItemTile(item: ShoppingItem) {
    val accent = GroceryCategoryCatalog.category(item).accent
    val label = item.quantity?.let { "${formatNumber(it)}× ${item.label}" } ?: item.label
    val shape = RoundedCornerShape(16.dp)
    Column(
        Modifier
            .aspectRatio(1f)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .background(Brush.linearGradient(listOf(accent.copy(alpha = 0.10f), Color.Transparent)))
            .border(0.5.dp, accent.copy(alpha = 0.10f), shape)
            .padding(start = 8.dp, end = 8.dp, top = 10.dp, bottom = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        ItemImage(item, 52.dp)
        Box(Modifier.height(34.dp), contentAlignment = Alignment.Center) {
            Text(
                label,
                fontSize = when {
                    label.length > 28 -> 11.sp
                    label.length > 16 -> 12.sp
                    else -> 14.sp
                },
                lineHeight = 15.sp,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** The product photo, else the provider's or the bundled grocery icon, else the initial. */
@Composable
fun ItemImage(item: ShoppingItem, size: Dp) {
    val accent = GroceryCategoryCatalog.category(item).accent
    // Product photos replace the icon, so only icon-only items show the sparkle.
    val pending = item.iconPending == true && item.imageURL == null
    Box(Modifier.size(size)) {
        if (item.imageURL != null) {
            SubcomposeAsyncImage(
                model = item.imageURL, contentDescription = null, contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
                error = { IconFallback(item, size, accent, pending) },
                loading = { IconFallback(item, size, accent, pending) },
            )
        } else {
            IconFallback(item, size, accent, pending)
        }
        AnimatedVisibility(
            pending, enter = scaleIn(initialScale = 0.4f) + fadeIn(), exit = scaleOut() + fadeOut(),
            modifier = Modifier.align(Alignment.TopEnd).offset(x = size * 0.14f, y = -size * 0.14f),
        ) { IconSparkle(size) }
    }
}

@Composable
private fun IconFallback(item: ShoppingItem, size: Dp, accent: Color, pending: Boolean) {
    val glow by rememberInfiniteTransition(label = "glow").animateFloat(
        initialValue = 0.12f, targetValue = if (pending) 0.26f else 0.12f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "glow",
    )
    val bundled = item.iconName?.let { bundledIcon(it) }
    Box(
        Modifier.fillMaxSize().background(accent.copy(alpha = if (pending) glow else 0.12f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        // A new icon from the server crossfades in instead of popping.
        Crossfade(item.iconName ?: item.iconURL ?: "local", label = "icon") { _ ->
            when {
                bundled != null -> TintedIcon(bundled, size, accent)
                item.iconURL != null -> AsyncImage(
                    model = item.iconURL, contentDescription = null,
                    colorFilter = ColorFilter.tint(accent),
                    modifier = Modifier.fillMaxSize().padding(size * 0.14f),
                )
                else -> LocalIcon(item, size, accent)
            }
        }
    }
}

@Composable
private fun LocalIcon(item: ShoppingItem, size: Dp, accent: Color) {
    val icon = GroceryIconCatalog.imageName(item.label)?.let { bundledIcon(it) }
    if (icon != null) {
        TintedIcon(icon, size, accent)
    } else {
        val initial = item.label.trim().firstOrNull()?.uppercase() ?: "?"
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(initial, color = accent, fontSize = (size.value * 0.46f).sp)
        }
    }
}

@Composable
private fun TintedIcon(image: ImageBitmap, size: Dp, accent: Color) {
    Image(
        image, contentDescription = null, colorFilter = ColorFilter.tint(accent),
        modifier = Modifier.fillMaxSize().padding(size * 0.14f),
    )
}

private val iconCache = ConcurrentHashMap<String, ImageBitmap>()

/** A grocery icon shipped with the app (assets/, shared with the Apple app). */
@Composable
private fun bundledIcon(name: String): ImageBitmap? {
    val context = LocalContext.current
    return remember(name) {
        iconCache[name] ?: runCatching {
            context.assets.open("$name.png").use { BitmapFactory.decodeStream(it).asImageBitmap() }
        }.getOrNull()?.also { iconCache[name] = it }
    }
}

/** Small badge on the icon's corner while the server matches or generates the icon. */
@Composable
private fun IconSparkle(size: Dp) {
    val description = stringResource(R.string.icon_is_being_created)
    val pulse by rememberInfiniteTransition(label = "sparkle").animateFloat(
        0.45f, 1f, infiniteRepeatable(tween(800), RepeatMode.Reverse), label = "sparkle",
    )
    Surface(
        shape = CircleShape, shadowElevation = 2.dp,
        modifier = Modifier.semantics { contentDescription = description }.testTag("icon-pending"),
    ) {
        Icon(
            Icons.Filled.AutoAwesome, null, tint = ShoppingAccent,
            modifier = Modifier.padding(maxOf(2.dp, size * 0.06f)).size(maxOf(9.dp, size * 0.3f)).alpha(pulse),
        )
    }
}

fun formatNumber(value: Double): String = DecimalFormat("0.##").format(value)

fun amount(item: ShoppingItem): String =
    item.quantity?.let { "${formatNumber(it)}${item.unit?.let { unit -> " $unit" } ?: ""} " } ?: ""
