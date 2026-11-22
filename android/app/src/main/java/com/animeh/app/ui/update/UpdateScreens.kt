package com.animeh.app.ui.update

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.animeh.app.data.remote.dto.AppUpdateDto
import com.animeh.app.ui.theme.DividerSubtle
import com.animeh.app.ui.theme.StatusWarning
import com.animeh.app.ui.theme.SurfaceBase
import com.animeh.app.ui.theme.SurfaceCard
import com.animeh.app.ui.theme.TextMuted
import com.animeh.app.ui.theme.TextPrimary
import com.animeh.app.ui.theme.TextSecondary

/**
 * The app is too old: a screen over everything, with no way past it but
 * updating.
 *
 * Back does nothing and taps do nothing. "Güncelle" opens the link the
 * operator set in the plugin, where the new APK is downloaded and installed
 * over this one; "Nasıl güncellenir?" unfolds the steps for doing that — the
 * part people get stuck on is the phone asking for permission to install from
 * the browser.
 *
 * Drawn as a plain page rather than a glowing card: the earlier version had a
 * pulsing amber halo, a gradient border, a gradient button and a coloured
 * shadow, and read as an ad. This is a notice, so it looks like one — one
 * warning colour on the icon, the accent on the one button that matters.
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
            .background(SurfaceBase)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { }
            .systemBarsPadding(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .widthIn(max = 460.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 32.dp),
        ) {
            Icon(
                Icons.Outlined.ErrorOutline,
                contentDescription = null,
                tint = StatusWarning,
                modifier = Modifier.size(32.dp),
            )

            Spacer(Modifier.height(20.dp))

            Text(
                "Güncelleme gerekli",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = TextPrimary,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "Animeh'in yeni sürümü yayında. Uygulamayı kullanmaya devam etmek için güncellemen gerekiyor.",
                style = MaterialTheme.typography.bodyLarge,
                color = TextSecondary,
            )

            Spacer(Modifier.height(16.dp))
            VersionLine(current, update.latestVersion)

            val notes = update.notes.lines().map { it.trim().trimStart('-', '•', '*').trim() }.filter { it.isNotEmpty() }
            if (notes.isNotEmpty()) {
                Spacer(Modifier.height(24.dp))
                Notes("Yenilikler", notes)
            }

            Spacer(Modifier.height(28.dp))

            Button(
                onClick = {
                    runCatching {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse(update.url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) {
                Icon(Icons.Outlined.Download, null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Güncelle", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }

            Spacer(Modifier.height(10.dp))

            OutlinedButton(
                onClick = { help = !help },
                shape = RoundedCornerShape(12.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, DividerSubtle),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = TextPrimary),
                modifier = Modifier.fillMaxWidth().height(48.dp),
            ) {
                Text(if (help) "Adımları gizle" else "Nasıl güncellenir?", style = MaterialTheme.typography.labelLarge)
            }

            AnimatedVisibility(help) {
                val steps = update.help.lines().map { it.trim() }.filter { it.isNotEmpty() }
                Column {
                    Spacer(Modifier.height(20.dp))
                    Notes(
                        "Nasıl güncellenir?",
                        steps.ifEmpty { listOf("Güncelle'ye bas, inen dosyayı aç ve kur.") },
                        numbered = true,
                    )
                }
            }

            Spacer(Modifier.height(20.dp))
            Text(
                "Yeni sürüm eskisinin üstüne kurulur; hesabın ve ilerlemen silinmez.",
                style = MaterialTheme.typography.bodySmall,
                color = TextMuted,
            )
        }
    }
}

/** The installed version struck through, then the one to install. */
@Composable
private fun VersionLine(current: String, latest: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            "v$current",
            color = TextMuted,
            style = MaterialTheme.typography.labelLarge,
            textDecoration = TextDecoration.LineThrough,
        )
        Text("  →  ", color = TextMuted, style = MaterialTheme.typography.labelLarge)
        Text(
            "v$latest",
            color = MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
        )
    }
}

/** A titled list, separated from what is above it by a hairline. */
@Composable
private fun Notes(title: String, lines: List<String>, numbered: Boolean = false) {
    Column(Modifier.fillMaxWidth()) {
        HorizontalDivider(color = DividerSubtle)
        Spacer(Modifier.height(16.dp))
        Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = TextPrimary)
        Spacer(Modifier.height(8.dp))
        lines.forEachIndexed { index, line ->
            Row(Modifier.padding(vertical = 4.dp)) {
                // Steps already numbered by the operator keep their own numbers.
                val text = if (numbered) line.replace(Regex("^\\d+[.)]\\s*"), "") else line
                Text(
                    if (numbered) "${index + 1}." else "–",
                    color = TextMuted,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.width(24.dp),
                )
                Text(text, color = TextSecondary, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

/** Once, on the first launch of a new version. */
@Composable
fun UpdateThanksDialog(update: AppUpdateDto, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(20.dp), color = SurfaceCard) {
            Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 12.dp)) {
                Text(
                    "Güncelleme tamamlandı",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "Animeh v${update.latestVersion} kuruldu. Güncellediğin için teşekkürler.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary,
                )

                val notes = update.notes.lines().map { it.trim().trimStart('-', '•', '*').trim() }.filter { it.isNotEmpty() }
                if (notes.isNotEmpty()) {
                    Spacer(Modifier.height(16.dp))
                    Notes("Bu sürümde", notes)
                }

                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) {
                        Text("Devam et", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}
