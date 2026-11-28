package com.animeh.app.ui.screens.shorts.wellbeing

import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

/** Günlük sınır seçenekleri (dk). */
val TOK_DAILY_LIMITS_MIN = listOf(40, 60, 90, 120)

/** Mola hatırlatıcısı seçenekleri (dk). */
val TOK_BREAK_REMINDERS_MIN = listOf(10, 20, 30)

/** SettingsStore anahtarındaki gün biçimi: `yyyy-MM-dd` (ISO). */
fun screenTimeDayKey(day: LocalDate): String = day.toString()

/** SettingsStore'daki tam anahtar adı: `tok_minutes_<yyyy-MM-dd>`. */
fun screenTimeStorageKey(day: LocalDate): String = "tok_minutes_${screenTimeDayKey(day)}"

/**
 * Ekran süresi sayacı (saf; saat ve saat dilimi enjekte edilir).
 *
 * - [dailyLimitMin] > 0 ise günlük kullanım sınıra ulaşınca [shouldBlock].
 * - [breakEveryMin] > 0 ise bu oturumda her N dakikada bir kez mola hatırlatması.
 * - Gün değişince günlük sayaç sıfırlanır (oturum sayacı sürer).
 */
class ScreenTime(
    var dailyLimitMin: Int = 0,
    var breakEveryMin: Int = 0,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    private val zone: ZoneId = ZoneId.systemDefault(),
) {
    var day: LocalDate = today()
        private set

    /** Bugünkü toplam kullanım. */
    var usedTodayMs: Long = 0
        private set

    /** Bu oturumdaki (uygulama açıldığından beri) kullanım. */
    var sessionMs: Long = 0
        private set

    private var remindersShown = 0

    val usedTodayMinutes: Int
        get() {
            rollIfNewDay()
            return (usedTodayMs / 60_000).toInt()
        }

    /** Kayıtlı değerle başlat (ör. SettingsStore `tok_minutes_<gün>`). Başka günün değeri yok sayılır. */
    fun restore(storedDay: LocalDate, usedMs: Long) {
        day = today()
        usedTodayMs = if (storedDay == day) usedMs.coerceAtLeast(0) else 0
    }

    /** Yeni oturum (uygulama açılışı, uzun aradan dönüş). */
    fun startSession() {
        sessionMs = 0
        remindersShown = 0
    }

    /**
     * Etkin izleme süresi ekler. Dönüş: [breakEveryMin] ayarlıysa şimdi mola
     * hatırlatması gösterilmeli mi (her N dakika eşiğinde yalnız bir kez true).
     */
    fun addUsage(deltaMs: Long): Boolean {
        if (deltaMs <= 0) return false
        rollIfNewDay()
        usedTodayMs += deltaMs
        sessionMs += deltaMs
        return if (breakEveryMin > 0) shouldRemind(breakEveryMin) else false
    }

    /** Bu oturumda her [intervalMin] dakikada bir kez true döner (≤ 0 ise kapalı). */
    fun shouldRemind(intervalMin: Int): Boolean {
        if (intervalMin <= 0) return false
        val due = (sessionMs / (intervalMin * 60_000L)).toInt()
        if (due > remindersShown) {
            remindersShown = due
            return true
        }
        return false
    }

    /** Günlük sınıra ulaşıldı mı (sınır kapalıysa hiçbir zaman). */
    fun shouldBlock(limitMin: Int = dailyLimitMin): Boolean {
        rollIfNewDay()
        return limitMin > 0 && usedTodayMs >= limitMin * 60_000L
    }

    /** Bugünün SettingsStore anahtar parçası (`yyyy-MM-dd`). */
    fun dayKey(): String {
        rollIfNewDay()
        return screenTimeDayKey(day)
    }

    /** Bugünün tam SettingsStore anahtar adı (`tok_minutes_<yyyy-MM-dd>`). */
    fun storageKey(): String {
        rollIfNewDay()
        return screenTimeStorageKey(day)
    }

    private fun rollIfNewDay() {
        val now = today()
        if (now != day) {
            day = now
            usedTodayMs = 0
        }
    }

    private fun today(): LocalDate = Instant.ofEpochMilli(nowMs()).atZone(zone).toLocalDate()
}

/**
 * Sınır PIN'inin saklanan özeti (SHA-256, onaltılık). PIN düz metin tutulmaz.
 * 4 haneli PIN'de bu bir kilit değil, "kazara değiştirme" önlemidir.
 */
fun hashScreenTimePin(pin: String): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(("animeh-tok:" + pin.trim()).toByteArray())
    return digest.joinToString("") { String.format(Locale.ROOT, "%02x", it) }
}

/** Girilen PIN saklanan özetle eşleşiyor mu; özet boşsa (PIN yok) her zaman true. */
fun checkScreenTimePin(pin: String, storedHash: String): Boolean =
    storedHash.isEmpty() || hashScreenTimePin(pin) == storedHash
