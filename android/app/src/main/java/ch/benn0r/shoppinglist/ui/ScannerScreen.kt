package ch.benn0r.shoppinglist.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.RemoveCircle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import ch.benn0r.shoppinglist.Demo
import ch.benn0r.shoppinglist.DebugOptions
import ch.benn0r.shoppinglist.R
import ch.benn0r.shoppinglist.app
import ch.benn0r.shoppinglist.data.AppStore
import ch.benn0r.shoppinglist.data.ProductMetadata
import coil3.compose.AsyncImage
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.Executors

private data class ScannedProduct(val barcode: String, val metadata: ProductMetadata?)
private data class LookupFailure(val title: Int, val message: Int)

/** The camera, a frame to aim at, then the product to confirm before adding it. */
@Composable
fun ScannerScreen(store: AppStore, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var code by remember { mutableStateOf<String?>(null) }
    var product by remember { mutableStateOf<ScannedProduct?>(null) }
    var lookingUp by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<LookupFailure?>(null) }
    var permitted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED,
        )
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { permitted = it }
    LaunchedEffect(Unit) { if (!permitted && !store.isDemo) permission.launch(Manifest.permission.CAMERA) }
    // Demo screenshots show a scanned product.
    LaunchedEffect(Unit) {
        if (store.isDemo && DebugOptions.demoScreen == "product") {
            delay(600)
            product = ScannedProduct("7612345678901", demoProduct(context))
        }
    }
    LaunchedEffect(code) {
        val value = code ?: return@LaunchedEffect
        if (lookingUp || product != null) return@LaunchedEffect
        lookingUp = true
        try {
            val metadata = context.app.lookup.find(value, store.lookupPreferences, store.customBarcodes, store.appLanguage)
            if (metadata == null) {
                failure = LookupFailure(R.string.product_not_found, R.string.no_product_was_found_for_this_barcode)
                code = null
            } else {
                product = ScannedProduct(value, metadata)
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            failure = LookupFailure(R.string.product_lookup_failed, R.string.check_your_connection_and_try_again)
            code = null
        } finally {
            lookingUp = false
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.exposeTestTags().fillMaxSize().background(Color.Black)) {
            when {
                store.isDemo -> Box(Modifier.fillMaxSize().background(Color(0xFF2A2F2E)))
                permitted -> CameraPreview(onCode = { if (code == null && product == null) code = it })
                else -> CameraPermission { permission.launch(Manifest.permission.CAMERA) }
            }
            ScannerOverlay(lookingUp)
            Row(
                Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.scan_product), color = Color.White,
                    style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 12.dp).weight(1f),
                )
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel), color = Color.White) }
            }
        }
    }
    product?.let { value ->
        ProductConfirmationSheet(
            product = value,
            onAdd = { label, quantity ->
                val metadata = value.metadata
                scope.launch {
                    store.addItem(
                        label = label, barcode = value.barcode, imageURL = metadata?.imageURL,
                        brand = metadata?.brand, stores = metadata?.stores.orEmpty(), quantity = quantity,
                        exactLabel = metadata?.exactLabel, genericLabel = metadata?.genericLabel,
                        productSource = metadata?.source, productType = metadata?.productType,
                        categoryHints = metadata?.categoryHints, metadataResolved = true,
                    )
                }
                product = null
                onDismiss()
            },
            onRescan = {
                product = null
                code = null
            },
        )
    }
    failure?.let { value ->
        AlertDialog(
            onDismissRequest = { failure = null },
            title = { Text(stringResource(value.title)) },
            text = { Text(stringResource(value.message)) },
            confirmButton = { TextButton(onClick = { failure = null }) { Text(stringResource(R.string.try_again)) } },
        )
    }
}

private fun demoProduct(context: android.content.Context) = ProductMetadata(
    label = Demo.productLabel(context), exactLabel = "Alpen Gut Raspberry Oat Yogurt",
    genericLabel = Demo.productLabel(context), brand = "Alpen Gut", stores = listOf(Demo.storeTitle(context)),
    source = "Open Food Facts", productType = "Yogurt", categoryHints = listOf("Yogurts"),
)

@Composable
private fun CameraPermission(onAllow: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Icons.Filled.QrCodeScanner, null, tint = Color.White, modifier = Modifier.size(54.dp))
        Spacer(Modifier.height(16.dp))
        Text(stringResource(R.string.allow_camera_access_to_scan_barcodes), color = Color.White)
        Spacer(Modifier.height(16.dp))
        Button(onClick = onAllow, colors = ButtonDefaults.buttonColors(containerColor = ShoppingAccent)) {
            Text(stringResource(R.string.allow_camera))
        }
    }
}

/** CameraX preview with ML Kit reading EAN, UPC and the other retail barcodes. */
@Composable
private fun CameraPreview(onCode: (String) -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val executor = remember { Executors.newSingleThreadExecutor() }
    val scanner = remember {
        BarcodeScanning.getClient(
            BarcodeScannerOptions.Builder().setBarcodeFormats(
                Barcode.FORMAT_EAN_8, Barcode.FORMAT_EAN_13, Barcode.FORMAT_UPC_A, Barcode.FORMAT_UPC_E,
                Barcode.FORMAT_CODE_128, Barcode.FORMAT_CODE_39, Barcode.FORMAT_CODE_93, Barcode.FORMAT_ITF,
            ).build(),
        )
    }
    DisposableEffect(Unit) {
        onDispose {
            scanner.close()
            executor.shutdown()
        }
    }
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { viewContext ->
            val view = PreviewView(viewContext).apply { scaleType = PreviewView.ScaleType.FILL_CENTER }
            val providerFuture = ProcessCameraProvider.getInstance(viewContext)
            providerFuture.addListener({
                val provider = providerFuture.get()
                val preview = Preview.Builder().build().also { it.surfaceProvider = view.surfaceProvider }
                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
                analysis.setAnalyzer(executor) { proxy ->
                    val image = proxy.image
                    if (image == null) {
                        proxy.close()
                        return@setAnalyzer
                    }
                    scanner.process(InputImage.fromMediaImage(image, proxy.imageInfo.rotationDegrees))
                        .addOnSuccessListener { codes ->
                            codes.firstNotNullOfOrNull { it.rawValue }?.let { value ->
                                ContextCompat.getMainExecutor(context).execute { onCode(value) }
                            }
                        }
                        .addOnCompleteListener { proxy.close() }
                }
                provider.unbindAll()
                provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
            }, ContextCompat.getMainExecutor(viewContext))
            view
        },
        onRelease = { ProcessCameraProvider.getInstance(context).get().unbindAll() },
    )
}

@Composable
private fun ScannerOverlay(lookingUp: Boolean) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val frameTop = (maxHeight * 0.28f).coerceIn(112.dp, 154.dp) + 40.dp
        Box(Modifier.fillMaxWidth().height(92.dp + 40.dp).background(Color.Black.copy(alpha = 0.46f)))
        Text(
            stringResource(R.string.align_the_barcode_inside_the_frame),
            color = Color.White, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 92.dp),
        )
        Box(
            Modifier.align(Alignment.TopCenter).offset(y = frameTop).padding(horizontal = 28.dp)
                .fillMaxWidth().height(126.dp).border(3.dp, Color(0xFF30B0C7), RoundedCornerShape(12.dp))
                .testTag("scanner-frame"),
        )
        Text(
            stringResource(R.string.ean_8_ean_13_upc_a_and_upc_e),
            color = Color.White.copy(alpha = 0.9f), style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.align(Alignment.TopCenter).offset(y = frameTop + 140.dp)
                .background(Color.Black.copy(alpha = 0.48f), CircleShape)
                .padding(horizontal = 12.dp, vertical = 7.dp),
        )
        if (lookingUp) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.56f)), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = Color.White)
                    Spacer(Modifier.height(12.dp))
                    Text(stringResource(R.string.looking_up_product_ellipsis), color = Color.White, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProductConfirmationSheet(
    product: ScannedProduct,
    onAdd: (String, Double?) -> Unit,
    onRescan: () -> Unit,
) {
    var label by remember { mutableStateOf(product.metadata?.label ?: "EAN ${product.barcode}") }
    var quantity by remember { mutableStateOf<Int?>(null) }
    ModalBottomSheet(onDismissRequest = onRescan, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.exposeTestTags().fillMaxWidth().padding(bottom = 24.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onRescan) { Text(stringResource(R.string.rescan)) }
                Text(
                    stringResource(R.string.add_item), style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
                TextButton(
                    onClick = { onAdd(label, quantity?.toDouble()) },
                    enabled = label.isNotBlank(),
                    modifier = Modifier.testTag("confirm-add-item"),
                ) { Text(stringResource(R.string.add), fontWeight = FontWeight.SemiBold) }
            }
            Box(Modifier.fillMaxWidth().height(140.dp).padding(8.dp), contentAlignment = Alignment.Center) {
                val imageURL = product.metadata?.imageURL
                if (imageURL != null) {
                    AsyncImage(imageURL, null, modifier = Modifier.fillMaxSize())
                } else {
                    Icon(Icons.Filled.QrCodeScanner, null, tint = Color(0xFF30B0C7), modifier = Modifier.size(54.dp))
                }
            }
            product.metadata?.brand?.takeIf { it.isNotEmpty() }?.let {
                Text(
                    it, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                )
            }
            Text(
                stringResource(R.string.item), style = MaterialTheme.typography.labelLarge,
                color = ShoppingAccent, modifier = Modifier.padding(start = 24.dp, top = 16.dp, bottom = 4.dp),
            )
            OutlinedTextField(
                value = label, onValueChange = { label = it }, label = { Text(stringResource(R.string.label)) },
                singleLine = true, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).testTag("product-label-field"),
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.quantity)) },
                trailingContent = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = { quantity = quantity?.let { if (it > 1) it - 1 else null } },
                            enabled = quantity != null,
                        ) { Icon(Icons.Filled.RemoveCircle, null, tint = ShoppingAccent) }
                        Text(quantity?.toString() ?: "—", modifier = Modifier.width(28.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                        IconButton(onClick = { quantity = minOf(99, (quantity ?: 0) + 1) }, enabled = quantity != 99) {
                            Icon(Icons.Filled.AddCircle, null, tint = ShoppingAccent)
                        }
                    }
                },
            )
            Text(
                stringResource(R.string.product_information), style = MaterialTheme.typography.labelLarge,
                color = ShoppingAccent, modifier = Modifier.padding(start = 24.dp, top = 8.dp),
            )
            DetailRow(stringResource(R.string.barcode), product.barcode)
            DetailRow(stringResource(R.string.source), product.metadata?.source ?: stringResource(R.string.no_match_found))
            product.metadata?.stores?.takeIf { it.isNotEmpty() }?.let {
                DetailRow(stringResource(R.string.stores), it.joinToString(", "))
            }
        }
    }
}
