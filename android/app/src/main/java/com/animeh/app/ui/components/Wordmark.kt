package com.animeh.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.animeh.app.ui.theme.AccentPrimary
import com.animeh.app.ui.theme.InkOnAccent
import com.animeh.app.ui.theme.TextPrimary

/**
 * The name, signed with its seal.
 *
 * A small vermilion stamp carrying "ア" beside the word, the way a print is
 * signed — the one piece of ornament the app allows itself, and always the
 * brand's own vermilion rather than the viewer's chosen accent, because it
 * is the app's signature and not theirs.
 */
@Composable
fun AnimehWordmark(modifier: Modifier = Modifier, height: Dp = 30.dp) {
    val scale = height.value / 30f

    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(height)
                .clip(RoundedCornerShape(5.dp * scale))
                .background(AccentPrimary),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "ア",
                style = TextStyle(fontSize = (18 * scale).sp, fontWeight = FontWeight.Bold, color = InkOnAccent),
            )
        }

        Spacer(Modifier.width(12.dp * scale))

        Text(
            text = "Animeh",
            style = TextStyle(
                fontSize = (32 * scale).sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.5 * scale).sp,
                color = TextPrimary,
            ),
        )
    }
}
