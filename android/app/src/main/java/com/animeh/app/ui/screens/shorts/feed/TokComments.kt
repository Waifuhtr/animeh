package com.animeh.app.ui.screens.shorts.feed

/** Yorum alanının üstündeki hızlı emoji çubuğu, plandaki sırayla. */
fun quickEmojis(): List<String> = listOf("😂", "😍", "🥰", "😭", "🔥", "👏", "😮", "🙏")

/** Yorum sıralaması (`GET /shorts/{id}/comments?sort=`). */
enum class TokCommentSort(val wire: String) { Top("top"), New("new") }
