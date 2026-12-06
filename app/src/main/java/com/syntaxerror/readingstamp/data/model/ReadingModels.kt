package com.syntaxerror.readingstamp.data.model

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/** 리딩 유형. DB에는 [code]가 그대로 저장된다. */
enum class ReadingCategory(
    val code: String,
    val label: String,
    val emoji: String
) {
    NEWS("NEWS", "키즈영어신문", "📰"),
    BOOK("BOOK", "영어책", "📚"),
    TEXTBOOK("TEXTBOOK", "교재", "📖"),
    ETC("ETC", "기타", "✏️");

    companion object {
        fun fromCode(code: String?): ReadingCategory =
            entries.firstOrNull { it.code == code } ?: ETC
    }
}

/** 부모가 남기는 칭찬 스티커. */
enum class StickerType(
    val label: String,
    val emoji: String
) {
    NONE("", ""),
    THUMBS_UP("잘했어", "👍"),
    CLAP("또박또박", "👏"),
    STAR("최고야", "⭐");

    companion object {
        fun fromName(name: String?): StickerType =
            entries.firstOrNull { it.name == name } ?: NONE
    }
}

/** 홈 상단 요약에 쓰는 통계. */
data class ReadingStats(
    val todayDone: Boolean = false,
    val todayCount: Int = 0,
    val monthDays: Int = 0,
    val monthCount: Int = 0,
    val streakDays: Int = 0,
    val totalSessions: Int = 0,
    val pendingCount: Int = 0
)

/** 책 제목별 "첫 녹음 vs 최근 녹음" 성장 비교. */
data class TitleComparison(
    val title: String,
    val first: com.syntaxerror.readingstamp.data.local.ReadingSessionEntity,
    val latest: com.syntaxerror.readingstamp.data.local.ReadingSessionEntity
) {
    val gapDays: Long
        get() = runCatching {
            ChronoUnit.DAYS.between(
                LocalDate.parse(first.date, DATE_FORMATTER),
                LocalDate.parse(latest.date, DATE_FORMATTER)
            )
        }.getOrDefault(0L)
}

val DATE_FORMATTER: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE

fun LocalDate.toDbDate(): String = format(DATE_FORMATTER)

fun String.toLocalDateOrNull(): LocalDate? =
    runCatching { LocalDate.parse(this, DATE_FORMATTER) }.getOrNull()

/** 125 -> "2:05" */
fun formatDuration(totalSec: Int): String {
    val safe = totalSec.coerceAtLeast(0)
    val minutes = safe / 60
    val seconds = safe % 60
    return "%d:%02d".format(minutes, seconds)
}

/** 125 -> "2분 5초" */
fun formatDurationKorean(totalSec: Int): String {
    val safe = totalSec.coerceAtLeast(0)
    val minutes = safe / 60
    val seconds = safe % 60
    return when {
        minutes == 0 -> "${seconds}초"
        seconds == 0 -> "${minutes}분"
        else -> "${minutes}분 ${seconds}초"
    }
}

/** "2026-12-06" -> "12월 6일 (토)" */
fun formatFriendlyDate(date: String): String {
    val parsed = date.toLocalDateOrNull() ?: return date
    val dayOfWeek = when (parsed.dayOfWeek.value) {
        1 -> "월"
        2 -> "화"
        3 -> "수"
        4 -> "목"
        5 -> "금"
        6 -> "토"
        else -> "일"
    }
    return "${parsed.monthValue}월 ${parsed.dayOfMonth}일 ($dayOfWeek)"
}
