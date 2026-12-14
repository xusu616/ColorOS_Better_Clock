package com.xvsu.cyproterone

import org.junit.Assert.*
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

class FortnightRuleTest {
    private val zone = ZoneId.of("Asia/Shanghai")
    private val time = LocalTime.of(9, 0)
    private val rule = FortnightRule(LocalDate.of(2026, 12, 13), FortnightRule.EVERY_OTHER_DAY)
    private fun at(date: String) = LocalDate.parse(date).atTime(time).atZone(zone).toInstant()

    @Test fun sundayDoesNotRepeatOnMonday() {
        assertEquals(at("2026-12-15"), rule.next(at("2026-12-13"), time, zone))
        assertFalse(rule.includes(LocalDate.of(2026, 12, 14)))
    }
    @Test fun cycleBoundaryDoesNotIntroduceAdjacentReminders() {
        assertEquals(at("2026-12-27"), rule.next(at("2026-12-25"), time, zone))
        assertFalse(rule.includes(LocalDate.of(2026, 12, 26)))
    }
    @Test fun continuesForYearsAcrossLeapDays() {
        var instant = at("2026-12-13").minusSeconds(1)
        var previous: LocalDate? = null
        repeat(2000) {
            val next = rule.next(instant, time, zone)
            val date = next.atZone(zone).toLocalDate()
            previous?.let { assertEquals(2, ChronoUnit.DAYS.between(it, date).toInt()) }
            assertEquals(time, next.atZone(zone).toLocalTime())
            previous = date; instant = next
        }
    }
    @Test fun oneDayTemplateKeepsFourteenDayInterval() {
        val single = FortnightRule(rule.anchor, 1)
        assertEquals(at("2026-12-27"), single.next(at("2026-12-13"), time, zone))
    }
    @Test fun futureAnchorNeverSchedulesBeforeStart() {
        assertEquals(at("2026-12-13"), rule.next(at("2025-01-01"), time, zone))
        assertNull(rule.previous(at("2026-12-13"), time, zone))
    }
    @Test fun skipOnceAdvancesToFollowingSelectedDate() {
        assertEquals(at("2026-12-17"), rule.next(at("2026-12-13"), time, zone, at("2026-12-15")))
        assertEquals(at("2026-12-13"), rule.previous(at("2026-12-15"), time, zone))
    }
    @Test fun nativeSkipHasAPreviousBoundaryEvenForFirstReminder() {
        assertEquals(at("2026-12-11"), rule.previous(at("2026-12-13"), time, zone, respectStart = false))
        assertNull(rule.previous(at("2026-12-13"), time, zone))
    }
    @Test fun dstUsesCalendarDaysInsteadOfFortyEightHours() {
        val newYork = ZoneId.of("America/New_York")
        val daylight = FortnightRule(LocalDate.of(2027, 3, 13), FortnightRule.EVERY_OTHER_DAY)
        val first = daylight.anchor.atTime(time).atZone(newYork).toInstant()
        val next = daylight.next(first, time, newYork)
        assertEquals(47, Duration.between(first, next).toHours().toInt())
        assertEquals(time, next.atZone(newYork).toLocalTime())
    }
    @Test fun everyValidMaskProducesExactlyItsSelectedDates() {
        val start = LocalDate.of(2028, 2, 20)
        for (mask in 1..FortnightRule.ALL_DAYS) {
            val custom = FortnightRule(start, mask)
            var reference = start.atTime(time).atZone(zone).toInstant().minusSeconds(1)
            for (day in 0L..41L) {
                val date = start.plusDays(day)
                if (mask and (1 shl (day % 14).toInt()) != 0) {
                    val expected = date.atTime(time).atZone(zone).toInstant()
                    assertEquals("mask=$mask day=$day", expected, custom.next(reference, time, zone))
                    reference = expected
                }
            }
        }
    }
    @Test(expected = IllegalArgumentException::class) fun emptyMaskIsRejected() { FortnightRule(rule.anchor, 0) }
    @Test(expected = IllegalArgumentException::class) fun outsideCycleIsRejected() { FortnightRule(rule.anchor, 1 shl 14) }
}
