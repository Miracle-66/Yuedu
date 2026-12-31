package yuedu.app

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale


fun pct(pos: Int, size: Int): String = when {
    size <= 0 -> "未读"
    pos <= 0 -> "未读"
    pos >= size -> "读完"
    else -> String.format(Locale.ROOT, "%.2f%%", pos * 100.0 / size)
}

fun duration(ms: Long): String {
    val m = ms / 60_000L
    return when {
        m <= 0 -> "不足 1 分钟"
        m < 60 -> "$m 分钟"
        else -> "${m / 60} 小时 ${m % 60} 分钟"
    }
}

fun minutes(ms: Long): Int = (ms / 60_000L).toInt()

fun dateText(ms: Long): String = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date(ms))

fun ago(nowMs: Long, thenMs: Long?): String {
    if (thenMs == null || thenMs <= 0) return ""
    val d = dayOf(nowMs) - dayOf(thenMs)
    return when {
        d <= 0L -> "今天"
        d == 1L -> "昨天"
        d < 7L -> "$d 天前"
        else -> dateText(thenMs)
    }
}

fun dayOf(ms: Long): Long = java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.systemDefault()).toLocalDate().toEpochDay()

fun clockText(nowMs: Long): String = SimpleDateFormat("HH:mm", Locale.ROOT).format(Date(nowMs))
