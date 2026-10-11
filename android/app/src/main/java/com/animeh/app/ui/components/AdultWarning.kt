package com.animeh.app.ui.components

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.animeh.app.R
import com.animeh.app.ui.theme.StatusError
import com.animeh.app.ui.theme.StatusWarning
import com.animeh.app.ui.theme.SurfaceBase
import com.animeh.app.ui.theme.TextPrimary
import com.animeh.app.ui.theme.TextSecondary

/**
 * The question asked before an episode of a flagged series plays.
 *
 * Shared between the anime page and the player rather than living on one of
 * them. The anime page is where it is meant to appear and where it reads as
 * part of the page; the player is the backstop, because playback can also be
 * started from a home rail, the library, a resumed episode or a deep link,
 * and a gate that only guards one screen guards nothing.
 *
 * Not dismissible by tapping outside, and "Vazgeç" is the plain-looking
 * action: an accidental tap on a poster should not start playing something
 * somebody deliberately marked, and the pause is the whole point.
 */
@Composable
fun AdultWarningDialog(
    onDismiss: () -> Unit,
    onContinue: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Filled.Warning, contentDescription = null, tint = StatusWarning) },
        title = { Text(stringResource(R.string.adult_warning_title)) },
        text = { Text(stringResource(R.string.adult_warning_body)) },
        confirmButton = {
            TextButton(onClick = onContinue) {
                Text(stringResource(R.string.adult_warning_continue))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

/**
 * The same question on a work's page, asked over its own cover.
 *
 * The cover is there, blurred past recognising, so the page still looks like
 * the place you meant to open and the choice is about something you can see
 * the shape of — rather than a grey box in front of nothing. Tapping anywhere
 * on it shows the page; back, or "Geri dön", leaves it, as the dialog did.
 *
 * Phones before Android 12 cannot blur a picture as it is drawn; there the
 * cover is darkened almost to black instead, which hides it just the same.
 */
@Composable
fun AdultGate(
    coverUrl: String,
    title: String,
    onDismiss: () -> Unit,
    onContinue: () -> Unit,
) {
    val canBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnClickOutside = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(SurfaceBase)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onContinue,
                ),
        ) {
            AsyncImage(
                model = coverUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().blur(48.dp),
            )
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = if (canBlur) 0.55f else 0.88f))
            )

            Column(
                Modifier.align(Alignment.Center).padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Surface(
                    shape = CircleShape,
                    color = StatusError,
                    modifier = Modifier.size(84.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            stringResource(R.string.adult_badge),
                            color = Color.White,
                            fontWeight = FontWeight.Black,
                            fontSize = 28.sp,
                        )
                    }
                }

                Spacer(Modifier.height(20.dp))

                if (title.isNotBlank()) {
                    Text(
                        title,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(8.dp))
                }

                Text(
                    stringResource(R.string.adult_gate_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary,
                    textAlign = TextAlign.Center,
                )

                Spacer(Modifier.height(28.dp))

                Button(
                    onClick = onContinue,
                    shape = RoundedCornerShape(26.dp),
                    modifier = Modifier.height(52.dp),
                ) {
                    Icon(Icons.Filled.Visibility, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.adult_gate_reveal))
                }

                Spacer(Modifier.height(8.dp))

                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.adult_gate_back), color = TextSecondary)
                }
            }
        }
    }
}
