package com.animeh.app.ui.screens.shorts.feed

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.animeh.app.R
import com.animeh.app.ui.screens.shorts.theme.TokColors

/**
 * The reasons the server accepts (`ShortsLibraryRepository::REPORT_REASONS`),
 * in the order the sheet lists them, each with its label.
 */
val TOK_REPORT_REASONS: List<Pair<String, Int>> = listOf(
    "spam" to R.string.tok_report_spam,
    "nudity" to R.string.tok_report_nudity,
    "violence" to R.string.tok_report_violence,
    "hate" to R.string.tok_report_hate,
    "harassment" to R.string.tok_report_harassment,
    "spoiler" to R.string.tok_report_spoiler,
    "copyright" to R.string.tok_report_copyright,
    "other" to R.string.tok_report_other,
)

/** "Neden şikâyet ediyorsun?" — one tap on a reason sends the report. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TokReportSheet(
    onDismiss: () -> Unit,
    onReason: (String) -> Unit,
    @StringRes title: Int = R.string.tok_report_title,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = TokColors.Sheet,
        contentColor = Color.White,
        shape = RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp),
    ) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 8.dp)) {
            Text(
                stringResource(title),
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 10.dp),
            )
            HorizontalDivider(color = TokColors.Divider)
            TOK_REPORT_REASONS.forEach { (code, label) ->
                Text(
                    stringResource(label),
                    fontSize = 15.sp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onReason(code); onDismiss() }
                        .padding(horizontal = 20.dp, vertical = 13.dp),
                )
            }
        }
    }
}
