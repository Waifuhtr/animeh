package com.animeh.app.ui.screens.shorts.feed

import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * The server's timestamp as epoch milliseconds, or null when it cannot be read.
 * Accepts ISO-8601 with an offset and MySQL's `yyyy-MM-dd HH:mm:ss` (UTC).
 */
fun parseTokTime(raw: String): Long? {
    val text = raw.trim()
    if (text.isEmpty()) return null
    runCatching { return OffsetDateTime.parse(text).toInstant().toEpochMilli() }
    runCatching {
        return LocalDateTime.parse(text.replace(' ', 'T')).toInstant(ZoneOffset.UTC).toEpochMilli()
    }
    return null
}

/**
 * How long ago, the short way a feed shows it: "şimdi", "5dk", "3sa", "2g",
 * "3h" (weeks), then the date. Null when the time is unknown.
 */
fun tokAgo(createdAt: String, nowMs: Long): String? {
    val at = parseTokTime(createdAt) ?: return null
    val seconds = ((nowMs - at) / 1000).coerceAtLeast(0)
    val minutes = seconds / 60
    val hours = minutes / 60
    val days = hours / 24
    return when {
        minutes < 1 -> "şimdi"
        hours < 1 -> "${minutes}dk"
        days < 1 -> "${hours}sa"
        days < 7 -> "${days}g"
        days < 28 -> "${days / 7}h"
        else -> DATE.format(java.time.Instant.ofEpochMilli(at).atOffset(ZoneOffset.UTC))
    }
}

private val DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM.yyyy")
