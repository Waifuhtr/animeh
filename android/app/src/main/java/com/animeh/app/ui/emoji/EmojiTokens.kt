package com.animeh.app.ui.emoji

/**
 * Splitting text into words and `:name:` emojis.
 *
 * Plain Kotlin, so it is tested without a screen. A name only becomes an
 * emoji when the list has it: `:)` and "saat 10:30:15" stay text, and so does
 * an emoji that has since been deleted.
 */
object EmojiTokens {

    sealed interface Part {
        data class Text(val value: String) : Part
        data class Emoji(val name: String) : Part
    }

    /** At least one letter: "10:30:15" is a time, not the emoji `:30:`. */
    private val SHORTCODE = Regex(":((?=[a-z0-9_]*[a-z])[a-z0-9_]{2,32}):")

    fun split(text: String, known: (String) -> Boolean): List<Part> {
        if (!text.contains(':')) return listOf(Part.Text(text))

        val parts = mutableListOf<Part>()
        var cursor = 0

        for (match in SHORTCODE.findAll(text)) {
            val name = match.groupValues[1]
            if (!known(name)) continue

            if (match.range.first > cursor) parts += Part.Text(text.substring(cursor, match.range.first))
            parts += Part.Emoji(name)
            cursor = match.range.last + 1
        }

        if (cursor < text.length) parts += Part.Text(text.substring(cursor))

        return parts.ifEmpty { listOf(Part.Text(text)) }
    }

    /** Whether a reaction is a custom emoji, and which: ":kedi:" → "kedi". */
    fun customName(reaction: String): String? =
        SHORTCODE.matchEntire(reaction.trim())?.groupValues?.get(1)

    /**
     * The everyday set, for the picker's second tab and the quick bar.
     * Kept short: a full Unicode keyboard is already on the phone.
     */
    val STANDARD: List<String> = listOf(
        "😂", "🤣", "😍", "🥰", "😘", "😊", "😎", "🤩",
        "😮", "😱", "😳", "🥺", "😭", "😢", "😡", "🤬",
        "🤔", "🙄", "😴", "🤯", "🥳", "😈", "💀", "👻",
        "❤️", "💔", "🔥", "✨", "💯", "👏", "👍", "👎",
        "🙏", "💪", "🤝", "👀", "🎉", "🍿", "⚔️", "🌸",
    )

    /** The reactions one tap away during a watch party. */
    val QUICK: List<String> = listOf("😂", "😱", "❤️", "🔥", "👏", "😭")
}
