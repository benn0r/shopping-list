package ch.benn0r.shoppinglist.ui

import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ch.benn0r.shoppinglist.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sin

/** The illustration's paper colour; the Android 12+ start screen uses the same (values-v31/themes.xml). */
private val Paper = Color(0xFFE9ECDE)

/**
 * The welcome shown when the app starts fresh: it picks up the system start screen (the launcher
 * icon) and adds groceries in the App Store artwork's style (drawable-nodpi/intro_illustration.webp,
 * generated with gpt-image-2 like apple/appstore/marketing/source), a scan across the cart and the app name, then fades
 * into the app. About 1.7 s; touches pass through, and it is skipped when animations are off.
 */
@Composable
fun IntroOverlay(onFinished: () -> Unit) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val animationsOff = remember {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
    val illustration = remember { Animatable(0f) }
    val zoom = remember { Animatable(1.08f) }
    val icon = remember { Animatable(1f) }
    val scan = remember { Animatable(0f) }
    val title = remember { Animatable(0f) }
    val overlay = remember { Animatable(1f) }

    LaunchedEffect(Unit) {
        if (animationsOff) {
            onFinished()
            return@LaunchedEffect
        }
        launch { illustration.animateTo(1f, tween(450)) }
        launch { zoom.animateTo(1f, tween(1700, easing = LinearOutSlowInEasing)) }
        launch {
            icon.animateTo(1.08f, tween(200))
            icon.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = 300f))
        }
        launch {
            delay(250)
            scan.animateTo(1f, tween(700, easing = FastOutSlowInEasing))
        }
        launch {
            delay(450)
            title.animateTo(1f, tween(400))
        }
        delay(1350)
        overlay.animateTo(0f, tween(350))
        onFinished()
    }

    Box(Modifier.fillMaxSize().graphicsLayer { alpha = overlay.value }.background(Paper)) {
        Image(
            painterResource(R.drawable.intro_illustration), contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().graphicsLayer {
                alpha = illustration.value
                scaleX = zoom.value
                scaleY = zoom.value
            },
        )
        // Same size and place as the start screen's icon, so the hand-over is seamless.
        Box(
            Modifier.align(Alignment.Center).size(160.dp)
                .graphicsLayer {
                    scaleX = icon.value
                    scaleY = icon.value
                }
                .shadow(12.dp * illustration.value, CircleShape)
                .clip(CircleShape)
                // The launcher icon's gradient (drawable/ic_launcher_background.xml): its 108dp layer
                // shows as 240dp here, of which the middle 160dp is visible.
                .background(
                    Brush.linearGradient(
                        listOf(Color(0xFF45B4A9), Color(0xFF0A9C96)),
                        start = Offset(-40f * density, -40f * density),
                        end = Offset(200f * density, 200f * density),
                    ),
                ),
            contentAlignment = Alignment.Center,
        ) {
            Image(painterResource(R.drawable.ic_splash), contentDescription = null, modifier = Modifier.requiredSize(240.dp))
            // A scan line sweeping once over the barcode in the cart.
            Canvas(Modifier.size(96.dp, 90.dp)) {
                val y = size.height * scan.value
                val glow = sin(PI * scan.value).toFloat()
                drawLine(
                    Brush.horizontalGradient(listOf(Color.Transparent, Color.White, Color.Transparent)),
                    start = Offset(0f, y), end = Offset(size.width, y),
                    strokeWidth = 3.dp.toPx(), alpha = glow,
                )
            }
        }
        Text(
            stringResource(R.string.app_name),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold,
            color = Color(0xFF0A6E63),
            modifier = Modifier.align(Alignment.Center).offset(y = 116.dp)
                .graphicsLayer {
                    alpha = title.value
                    translationY = (1f - title.value) * 12.dp.toPx()
                },
        )
    }
}
