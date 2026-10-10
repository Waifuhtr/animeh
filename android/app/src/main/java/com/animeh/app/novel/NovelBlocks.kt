package com.animeh.app.novel

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.animeh.app.data.remote.dto.NovelImageDto
import com.animeh.app.novel.NovelMarkup.Block
import com.animeh.app.reader.FallbackImage

/**
 * One block of a chapter, drawn.
 *
 * Shared by the reader and the editor's preview, so what an editor checks
 * before publishing is exactly what a reader will see.
 *
 * @param images addresses for `img:` pictures, from the server.
 * @param localImages bytes for `file:` pictures, during an import.
 */
@Composable
fun NovelBlock(
    block: Block,
    settings: NovelReaderSettings,
    images: Map<String, NovelImageDto> = emptyMap(),
    localImages: Map<String, ByteArray> = emptyMap(),
    modifier: Modifier = Modifier,
) {
    val family = if (settings.serif) FontFamily.Serif else FontFamily.SansSerif
    val body = TextStyle(
        fontFamily = family,
        fontSize = settings.fontSize.sp,
        lineHeight = (settings.fontSize * settings.lineHeight).sp,
        color = settings.theme.text,
        textAlign = if (settings.justify) TextAlign.Justify else TextAlign.Start,
    )

    when (block) {
        is Block.Heading -> Text(
            annotated(block.spans),
            style = body.copy(
                fontSize = (settings.fontSize * headingScale(block.level)).sp,
                lineHeight = (settings.fontSize * headingScale(block.level) * 1.3f).sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Start,
            ),
            modifier = modifier.fillMaxWidth().padding(top = 18.dp, bottom = 10.dp),
        )

        is Block.Paragraph -> Text(
            annotated(block.spans),
            // A first-line indent, as a printed novel has, rather than a gap
            // between every paragraph — dialogue reads as a conversation then,
            // not as a list.
            style = body.copy(textIndent = TextIndent(firstLine = 1.2.em)),
            modifier = modifier.fillMaxWidth().padding(bottom = (settings.fontSize * 0.55f).dp),
        )

        is Block.Quote -> Row(modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(vertical = 8.dp)) {
            Box(
                Modifier
                    .width(3.dp)
                    .fillMaxHeight()
                    .background(settings.theme.muted.copy(alpha = 0.6f))
            )
            Text(
                annotated(block.spans),
                style = body.copy(fontStyle = FontStyle.Italic, color = settings.theme.text.copy(alpha = 0.85f)),
                modifier = Modifier.padding(start = 12.dp),
            )
        }

        is Block.SceneBreak -> Text(
            "⁂",
            style = body.copy(textAlign = TextAlign.Center, color = settings.theme.muted, fontSize = (settings.fontSize + 2).sp),
            modifier = modifier.fillMaxWidth().padding(vertical = 18.dp),
        )

        is Block.Image -> Column(
            modifier.fillMaxWidth().padding(vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val local = if (block.scheme == "file") localImages[block.ref] else null

            when {
                local != null -> LocalImage(local)

                block.scheme == "img" && images[block.ref] != null -> FallbackImage(
                    candidates = images.getValue(block.ref).candidates,
                    contentDescription = block.alt.ifBlank { null },
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)),
                    label = "Roman görseli img:${block.ref}",
                )

                else -> Text(
                    "[Görsel bulunamadı: ${block.ref}]",
                    style = MaterialTheme.typography.labelMedium,
                    color = settings.theme.muted,
                )
            }

            if (block.alt.isNotBlank()) {
                Text(
                    block.alt,
                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = family),
                    color = settings.theme.muted,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
    }
}

@Composable
private fun LocalImage(bytes: ByteArray) {
    val bitmap = remember(bytes) {
        runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= 1080) sample *= 2
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
        }.getOrNull()
    }

    if (bitmap != null) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = null,
            contentScale = ContentScale.FillWidth,
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)),
        )
    } else {
        Text("[Görsel açılamadı]", style = MaterialTheme.typography.labelMedium)
    }
}

private fun headingScale(level: Int): Float = when (level) {
    1 -> 1.45f
    2 -> 1.25f
    else -> 1.1f
}

/** Spans to a styled string. */
fun annotated(spans: List<NovelMarkup.Span>): AnnotatedString = buildAnnotatedString {
    spans.forEach { span ->
        val style = SpanStyle(
            fontWeight = if (span.bold) FontWeight.Bold else null,
            fontStyle = if (span.italic) FontStyle.Italic else null,
        )
        pushStyle(style)
        append(span.text)
        pop()
    }
}
