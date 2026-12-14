package com.xvsu.cyproterone

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** 按当地日历日期取模，不能用 24 小时毫秒差代替天数（夏令时）。 */
data class FortnightRule(val anchor: LocalDate, val mask: Int) {
    init { require(mask in 1..ALL_DAYS) { "请选择至少一天，且日期必须在 14 天内" } }

    fun includes(date: LocalDate): Boolean {
        if (date < anchor) return false
        return selected(date)
    }

    private fun selected(date: LocalDate): Boolean {
        val index = Math.floorMod(ChronoUnit.DAYS.between(anchor, date), 14L).toInt()
        return mask and (1 shl index) != 0
    }

    fun next(after: Instant, time: LocalTime, zone: ZoneId, skip: Instant? = null): Instant {
        var date = maxOf(anchor, after.atZone(zone).toLocalDate())
        // 非空的 14 天模板，加上可选的跳过一次，最多查找两个周期。
        repeat(29) {
            if (includes(date)) {
                val candidate = date.atTime(time).atZone(zone).toInstant()
                if (candidate > after && candidate != skip) return candidate
            }
            date = date.plusDays(1)
        }
        error("非空模板应在两个周期内产生下一次提醒")
    }

    // 原生“跳过一次”用前一个周期点界定取消区间；它可以在起始日期之前，但不会用于安排响铃。
    fun previous(before: Instant, time: LocalTime, zone: ZoneId, respectStart: Boolean = true): Instant? {
        var date = before.atZone(zone).toLocalDate()
        repeat(15) {
            if (respectStart && date < anchor) return null
            if (selected(date)) {
                val candidate = date.atTime(time).atZone(zone).toInstant()
                if (candidate < before) return candidate
            }
            date = date.minusDays(1)
        }
        error("非空模板应在一个周期内产生上一次提醒")
    }

    companion object {
        const val ALL_DAYS = (1 shl 14) - 1
        const val EVERY_OTHER_DAY = 0x1555
    }
}
