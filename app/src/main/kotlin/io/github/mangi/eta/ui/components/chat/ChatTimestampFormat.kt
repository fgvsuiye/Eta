package io.github.mangi.eta.ui.components.chat

import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

private val TIME_ONLY_FMT = DateTimeFormatter.ofPattern("HH:mm")
private val ZH_MONTH_DAY_TIME_FMT = DateTimeFormatter.ofPattern("M月d日 HH:mm")
private val EN_MONTH_DAY_TIME_FMT = DateTimeFormatter.ofPattern("MMM d, HH:mm", Locale.ENGLISH)
private val ZH_FULL_DATE_TIME_FMT = DateTimeFormatter.ofPattern("yyyy年M月d日 HH:mm")
private val EN_FULL_DATE_TIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.ENGLISH)

/**
 * 消息时间戳（源自 eta-flat）：当天只显示 HH:mm，同年显示月日+时间，跨年显示完整日期。
 * epochMillis <= 0 返回空串（历史消息无时间戳时不显示）。
 */
internal fun formatMessageTimestamp(
    epochMillis: Long,
    nowMillis: Long = System.currentTimeMillis(),
    locale: Locale = Locale.getDefault(),
    zoneId: ZoneId = ZoneId.systemDefault(),
): String {
    if (epochMillis <= 0L) return ""
    val msgTime = ZonedDateTime.ofInstant(Instant.ofEpochMilli(epochMillis), zoneId)
    val nowTime = ZonedDateTime.ofInstant(Instant.ofEpochMilli(nowMillis), zoneId)
    val isZh = locale.language.startsWith("zh", ignoreCase = true)
    return when {
        msgTime.year == nowTime.year && msgTime.dayOfYear == nowTime.dayOfYear ->
            TIME_ONLY_FMT.format(msgTime)
        msgTime.year == nowTime.year ->
            if (isZh) ZH_MONTH_DAY_TIME_FMT.format(msgTime) else EN_MONTH_DAY_TIME_FMT.format(msgTime)
        else ->
            if (isZh) ZH_FULL_DATE_TIME_FMT.format(msgTime) else EN_FULL_DATE_TIME_FMT.format(msgTime)
    }
}
