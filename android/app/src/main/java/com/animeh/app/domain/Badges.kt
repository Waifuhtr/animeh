package com.animeh.app.domain

import com.animeh.app.data.remote.dto.UserStatsDto

/**
 * Badges for what somebody has watched and read.
 *
 * Worked out on the phone from the numbers the profile already carries, so
 * there is nothing new to store and nothing to award: a badge is simply true
 * once its number is reached, and shows how far along it is until then.
 */
data class Badge(
    val id: String,
    val emoji: String,
    val title: String,
    val description: String,
    val current: Long,
    val target: Long,
) {
    val earned: Boolean get() = current >= target
    val fraction: Float get() = if (target <= 0) 1f else (current.toFloat() / target).coerceIn(0f, 1f)
}

object Badges {

    fun from(stats: UserStatsDto): List<Badge> {
        val hours = stats.secondsWatched / 3600
        val shelves = listOf(
            stats.episodesCompleted > 0,
            stats.manga.chaptersCompleted > 0,
            stats.novel.chaptersCompleted > 0,
        ).count { it }

        return listOf(
            Badge("first", "🎬", "İlk adım", "İlk bölümünü bitir.", stats.episodesCompleted.toLong(), 1),
            Badge("marathon", "🍿", "Maratoncu", "50 bölüm izle.", stats.episodesCompleted.toLong(), 50),
            Badge("legend", "🏆", "Efsane izleyici", "250 bölüm izle.", stats.episodesCompleted.toLong(), 250),
            Badge("hours10", "⏱️", "10 saat", "Toplam 10 saat izle.", hours, 10),
            Badge("hours100", "⌛", "100 saat", "Toplam 100 saat izle.", hours, 100),
            Badge("finisher", "✅", "Seri bitirici", "5 seriyi sonuna kadar izle.", stats.worksCompleted.toLong(), 5),
            Badge("pages", "📖", "Sayfa çeviren", "10 manga bölümü oku.", stats.manga.chaptersCompleted.toLong(), 10),
            Badge("mangaworm", "📚", "Manga kurdu", "100 manga bölümü oku.", stats.manga.chaptersCompleted.toLong(), 100),
            Badge("bookworm", "📘", "Kitap kurdu", "10 roman bölümü oku.", stats.novel.chaptersCompleted.toLong(), 10),
            Badge("collector", "❤️", "Koleksiyoncu", "10 eseri favorilerine ekle.", stats.favorites.toLong(), 10),
            Badge("allround", "🌈", "Her telden", "Anime, manga ve romandan birer bölüm bitir.", shelves.toLong(), 3),
        )
    }
}
