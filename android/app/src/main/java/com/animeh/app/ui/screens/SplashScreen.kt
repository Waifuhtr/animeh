package com.animeh.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.animeh.app.ui.theme.AccentBright
import com.animeh.app.ui.theme.AccentDeep
import com.animeh.app.ui.theme.AccentPrimary
import com.animeh.app.ui.components.AnimehWordmark
import com.animeh.app.ui.theme.InkOnAccent
import com.animeh.app.ui.theme.SurfaceBase
import com.animeh.app.ui.theme.SurfaceOverlay
import com.animeh.app.ui.theme.TextPrimary
import kotlinx.coroutines.delay

/**
 * What the app shows while it has nothing to show.
 *
 * Drawn over the app rather than instead of it, so everything underneath is
 * composing and loading the whole time this is up — the point is to hide the
 * skeleton, not to delay reaching it.
 *
 * Three timings, and each is there for a different failure:
 *
 * - a **minimum**, because a launch that resolves in 200ms would otherwise
 *   flash this on and off, which looks like a glitch rather than a splash;
 * - the **gate**, which is the actual answer to "is there anything to show";
 * - a **maximum**, because a phone with no connection never gets an answer,
 *   and an animation that runs forever is a broken app.
 */
// Short: the minimum only has to stop a flash, and every millisecond of it is
// a millisecond the app looks slower than it is.
private const val MINIMUM_MS = 350L
private const val MAXIMUM_MS = 6_000L

@Composable
fun SplashOverlay(ready: Boolean, modifier: Modifier = Modifier) {
    var visible by remember { mutableStateOf(true) }
    var minimumPassed by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        delay(MINIMUM_MS)
        minimumPassed = true

        // The backstop runs regardless of the gate: this is the case where
        // nothing is coming.
        delay(MAXIMUM_MS - MINIMUM_MS)
        visible = false
    }

    LaunchedEffect(ready, minimumPassed) {
        if (ready && minimumPassed) visible = false
    }

    AnimatedVisibility(
        visible = visible,
        enter = EnterTransition.None,
        exit = fadeOut(tween(durationMillis = 420)),
        modifier = modifier,
    ) {
        SplashContent()
    }
}

@Composable
private fun SplashContent() {
    // The mark arrives rather than appearing: one fade and a small rise, once.
    val enter = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        enter.animateTo(1f, tween(420, easing = FastOutSlowInEasing))
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(SurfaceBase)
            // A coloured box does not stop a touch in Compose, and the home
            // screen is live underneath this one: without swallowing them,
            // a tap during the launch animation opens whatever card happens
            // to be behind it.
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent().changes.forEach { it.consume() }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        // The wordmark and its seal: a small vermilion stamp beside the name,
        // the way a print is signed. No glow behind it and no gradient in it;
        // the earlier splash had both, plus a spinning gradient ring, and
        // looked like every generated launch screen.
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.graphicsLayer {
                alpha = enter.value
                translationY = (1f - enter.value) * 12.dp.toPx()
            },
        ) {
            AnimehWordmark()

            Spacer(Modifier.height(28.dp))

            // The loading indicator: a thin line, the width of the name.
            LinearProgressIndicator(
                modifier = Modifier
                    .width(96.dp)
                    .height(2.dp)
                    .clip(RoundedCornerShape(1.dp)),
                color = AccentPrimary,
                trackColor = SurfaceOverlay,
            )
        }
    }
}
