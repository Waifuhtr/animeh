package com.animeh.app.ui.screens.shorts.feed

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.animeh.app.R
import com.animeh.app.ui.screens.shorts.TokIcons
import com.animeh.app.ui.screens.shorts.theme.TokColors

/**
 * What a /tok/ link shows when its video is gone or not visible to this
 * viewer. The two cases read the same on purpose: telling them apart would
 * tell a stranger that a private video exists.
 */
@Composable
fun GhostVideoScreen(onFeed: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxSize().background(Color.Black).padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(TokIcons.EyeOff, null, tint = TokColors.Muted, modifier = Modifier.size(56.dp))
        Spacer(Modifier.height(14.dp))
        Text(
            stringResource(R.string.tok_ghost_missing),
            color = Color.White,
            fontSize = 16.sp,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(18.dp))
        Button(
            onClick = onFeed,
            colors = ButtonDefaults.buttonColors(containerColor = TokColors.Red, contentColor = Color.White),
            shape = RoundedCornerShape(4.dp),
        ) { Text(stringResource(R.string.tok_ghost_to_feed)) }
    }
}
