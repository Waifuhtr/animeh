package com.animeh.app.ui.update

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.animeh.app.data.remote.dto.AppUpdateDto
import com.animeh.app.ui.theme.SurfaceBase

private val Amber = Color(0xFFFBBF24)
private val AmberDeep = Color(0xFFF59E0B)
private val Ember = Color(0xFFEA580C)
private val CardTop = Color(0xFF241A3A)
private val CardBottom = Color(0xFF15111F)

/**
 * The app is too old: a screen over everything, with no way past it but
 * updating.
 *
 * Back does nothing and taps outside the card do nothing. "Güncelle" opens
 * the link the operator set in the plugin, where the new APK is downloaded
 * and installed over this one; beside it, "Nasıl güncellenir?" opens the
 * steps for doing that — the part people get stuck on is the phone asking
 * for permission to install from the browser.
 */
@Composable
fun UpdateRequiredOverlay(update: AppUpdateDto, current: String) {
    val context = LocalContext.current
    var help by rememberSaveable { mutableStateOf(false) }

    // Nowhere to go back to: the app behind this is the version being replaced.
    BackHandler { }

    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xF20B0A10), Color(0xFA0B0A10))))
            .drawBehind {
                // A warm glow behind the card, where the warning is.
                drawCircle(
                    Brush.radialGradient(
                        listOf(AmberDeep.copy(alpha = 0.22f), Color.Transparent),
                        center = Offset(size.width / 2f, size.height * 0.3f),
                        radius = size.minDimension * 0.75f,
                    ),
                    radius = size.minDimension * 0.75f,
                    center = Offset(size.width / 2f, size.height * 0.3f),
                )
            }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { }
            .systemBarsPadding(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .padding(horizontal = 20.dp, vertical = 16.dp)
                .widthIn(max = 460.dp)
                .fillMaxWidth()
                .shadow(30.dp, RoundedCornerShape(28.dp), ambientColor = AmberDeep, spotColor = AmberDeep)
                .clip(RoundedCornerShape(28.dp))
                .background(Brush.verticalGradient(listOf(CardTop, CardBottom)))
                .border(1.dp, Brush.verticalGradient(listOf(Amber.copy(alpha = 0.7f), Amber.copy(alpha = 0.08f))), RoundedCornerShape(28.dp))
                .verticalScroll(rememberScrollState())
                .padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            WarningMark()

            Spacer(Modifier.height(16.dp))

            Text(
                "Güncelleme gerekli",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = Color(0xFFFFF7E6),
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "Animeh'in yeni sürümü yayında. Uygulamayı kullanmaya devam etmek için güncellemen gerekiyor.",
                style = MaterialTheme.typography.bodyMedium,
                color = Color(0xFFD9CFEA),
                textAlign = TextAlign.Center,
            )

            Spacer(Modifier.height(14.dp))
            VersionChips(current, update.latestVersion)

            val notes = update.notes.lines().map { it.trim().trimStart('-', '•', '*').trim() }.filter { it.isNotEmpty() }
            if (notes.isNotEmpty()) {
                Spacer(Modifier.height(16.dp))
                NotesBox("Yenilikler", notes)
            }

            Spacer(Modifier.height(18.dp))

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier
                        .weight(1.25f)
                        .height(54.dp)
                        .shadow(14.dp, RoundedCornerShape(50), ambientColor = AmberDeep, spotColor = AmberDeep)
                        .clip(RoundedCornerShape(50))
                        .background(Brush.horizontalGradient(listOf(Amber, AmberDeep, Ember)))
                        .clickable {
                            runCatching {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse(update.url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                )
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Download, null, tint = Color(0xFF1C1206), modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Güncelle", color = Color(0xFF1C1206), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
                }

                // The help, right beside the button it is about.
                Surface(
                    onClick = { help = !help },
                    shape = RoundedCornerShape(50),
                    color = Color.Transparent,
                    border = BorderStroke(1.dp, Amber.copy(alpha = 0.55f)),
                    modifier = Modifier.weight(1f).height(54.dp),
                ) {
                    Row(
                        Modifier.padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Icon(Icons.Filled.HelpOutline, null, tint = Amber, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "Nasıl güncellenir?",
                            color = Amber,
                            style = MaterialTheme.typography.labelLarge,
                            textAlign = TextAlign.Center,
                            lineHeight = 15.sp,
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Info, null, tint = Color(0xFFB9B4CC), modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    "Yeni sürüm eskisinin üstüne kurulur; hesabın ve ilerlemen silinmez.",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFFB9B4CC),
                )
            }

            AnimatedVisibility(help) {
                val steps = update.help.lines().map { it.trim() }.filter { it.isNotEmpty() }
                Column {
                    Spacer(Modifier.height(14.dp))
                    NotesBox("Nasıl güncellenir?", steps.ifEmpty { listOf("Güncelle'ye bas, inen dosyayı aç ve kur.") }, numbered = true)
                }
            }
        }
    }
}

/** A warning triangle in a glowing disc, with a ring that keeps pulsing outward. */
@Composable
private fun WarningMark() {
    val pulse = rememberInfiniteTransition(label = "warning")
    val ring = pulse.animateFloat(0f, 1f, infiniteRepeatable(tween(1_800, easing = LinearOutSlowInEasing)), label = "ring")
    val breathe = pulse.animateFloat(0.92f, 1.04f, infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "breathe")

    Box(Modifier.size(112.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val r = size.minDimension / 2f
            drawCircle(
                Amber.copy(alpha = (1f - ring.value) * 0.6f),
                radius = r * (0.62f + 0.38f * ring.value),
                style = Stroke(width = 3.dp.toPx()),
            )
            drawCircle(
                Brush.radialGradient(listOf(Amber.copy(alpha = 0.45f), AmberDeep.copy(alpha = 0.12f), Color.Transparent)),
                radius = r * 0.78f,
            )
        }

        Box(
            Modifier
                .size(72.dp)
                .graphicsLayer { scaleX = breathe.value; scaleY = breathe.value }
                .clip(CircleShape)
                .background(Brush.linearGradient(listOf(Color(0xFF3A2410), Color(0xFF1E140A))))
                .border(2.dp, Brush.linearGradient(listOf(Amber, Ember)), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.Warning, "Uyarı", tint = Amber, modifier = Modifier.size(42.dp))
        }
    }
}

@Composable
private fun VersionChips(current: String, latest: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            "v$current",
            color = Color(0xFF8A8499),
            style = MaterialTheme.typography.labelLarge,
            textDecoration = TextDecoration.LineThrough,
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(Color.White.copy(alpha = 0.06f))
                .padding(horizontal = 12.dp, vertical = 6.dp),
        )
        Text("  →  ", color = Amber, fontWeight = FontWeight.Bold)
        Text(
            "v$latest",
            color = Color(0xFF1C1206),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(Brush.horizontalGradient(listOf(Amber, AmberDeep)))
                .padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }
}

@Composable
private fun NotesBox(title: String, lines: List<String>, numbered: Boolean = false) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Color.White.copy(alpha = 0.05f))
            .border(1.dp, Color.White.copy(alpha = 0.06f), RoundedCornerShape(16.dp))
            .padding(14.dp),
    ) {
        Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = Amber)
        Spacer(Modifier.height(6.dp))
        lines.forEachIndexed { index, line ->
            Row(Modifier.padding(vertical = 3.dp)) {
                // Steps already numbered by the operator keep their own numbers.
                val text = if (numbered) line.replace(Regex("^\\d+[.)]\\s*"), "") else line
                Text(
                    if (numbered) "${index + 1}." else "•",
                    color = Amber,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.width(20.dp),
                )
                Text(text, color = Color(0xFFE7E1F2), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

/** Once, on the first launch of a new version. */
@Composable
fun UpdateThanksDialog(update: AppUpdateDto, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(28.dp))
                .background(Brush.verticalGradient(listOf(Color(0xFF2A1F4A), SurfaceBase)))
                .border(1.dp, Color(0xFFA78BFA).copy(alpha = 0.5f), RoundedCornerShape(28.dp))
                .padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("🎉", fontSize = 48.sp)
            Spacer(Modifier.height(8.dp))
            Text(
                "Güncellediğin için teşekkürler!",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "Artık Animeh v${update.latestVersion} sürümündesin. İyi seyirler 💜",
                style = MaterialTheme.typography.bodyMedium,
                color = Color(0xFFD9CFEA),
                textAlign = TextAlign.Center,
            )

            val notes = update.notes.lines().map { it.trim().trimStart('-', '•', '*').trim() }.filter { it.isNotEmpty() }
            if (notes.isNotEmpty()) {
                Spacer(Modifier.height(14.dp))
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.White.copy(alpha = 0.05f))
                        .padding(14.dp),
                ) {
                    Text("Bu sürümde", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = Color(0xFFC4B5FD))
                    Spacer(Modifier.height(6.dp))
                    notes.forEach { line ->
                        Text("•  $line", color = Color(0xFFE7E1F2), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 2.dp))
                    }
                }
            }

            Spacer(Modifier.height(18.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Brush.horizontalGradient(listOf(Color(0xFF7C3AED), Color(0xFFA855F7))))
                    .clickable(onClick = onDismiss),
                contentAlignment = Alignment.Center,
            ) {
                Text("Devam et", color = Color.White, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
        }
    }
}
