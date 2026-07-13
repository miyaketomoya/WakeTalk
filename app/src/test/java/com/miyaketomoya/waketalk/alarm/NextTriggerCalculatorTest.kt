package com.miyaketomoya.waketalk.alarm

import com.miyaketomoya.waketalk.data.DayOfWeekMask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.ZoneId
import java.time.ZonedDateTime

class NextTriggerCalculatorTest {

    private val zone = ZoneId.of("Asia/Tokyo")

    // 2026-07-13 は月曜日
    private fun monday(hour: Int, minute: Int): ZonedDateTime =
        ZonedDateTime.of(2026, 7, 13, hour, minute, 0, 0, zone)

    @Test
    fun `繰り返しなし - 未来の時刻なら当日`() {
        val now = monday(6, 0)
        val next = NextTriggerCalculator.next(now, 7, 0, 0)
        assertEquals(monday(7, 0), next)
    }

    @Test
    fun `繰り返しなし - 過ぎた時刻なら翌日`() {
        val now = monday(8, 0)
        val next = NextTriggerCalculator.next(now, 7, 0, 0)
        assertEquals(monday(7, 0).plusDays(1), next)
    }

    @Test
    fun `繰り返しなし - ちょうど同時刻なら翌日`() {
        val now = monday(7, 0)
        val next = NextTriggerCalculator.next(now, 7, 0, 0)
        assertEquals(monday(7, 0).plusDays(1), next)
    }

    @Test
    fun `毎日 - 当日の未来時刻`() {
        val everyday = 0b1111111
        val now = monday(6, 59)
        val next = NextTriggerCalculator.next(now, 7, 0, everyday)
        assertEquals(monday(7, 0), next)
    }

    @Test
    fun `平日のみ - 金曜夜の次は月曜`() {
        val weekdays = 0b0011111 // 月〜金
        val friday = monday(22, 0).plusDays(4)
        val next = NextTriggerCalculator.next(friday, 7, 0, weekdays)
        assertEquals(DayOfWeek.MONDAY, next.dayOfWeek)
        assertEquals(monday(7, 0).plusWeeks(1), next)
    }

    @Test
    fun `週1回 - 同曜日の過ぎた時刻なら翌週`() {
        val mondayOnly = 0b0000001
        val now = monday(8, 0)
        val next = NextTriggerCalculator.next(now, 7, 0, mondayOnly)
        assertEquals(monday(7, 0).plusWeeks(1), next)
    }

    @Test
    fun `週末のみ - 月曜朝の次は土曜`() {
        val weekend = 0b1100000 // 土日
        val now = monday(8, 0)
        val next = NextTriggerCalculator.next(now, 7, 0, weekend)
        assertEquals(DayOfWeek.SATURDAY, next.dayOfWeek)
        assertEquals(monday(7, 0).plusDays(5), next)
    }

    @Test
    fun `曜日マスクの操作`() {
        var mask = 0
        mask = DayOfWeekMask.toggle(mask, DayOfWeek.MONDAY.value)
        mask = DayOfWeekMask.toggle(mask, DayOfWeek.SUNDAY.value)
        assertTrue(DayOfWeekMask.contains(mask, DayOfWeek.MONDAY.value))
        assertTrue(DayOfWeekMask.contains(mask, DayOfWeek.SUNDAY.value))
        assertFalse(DayOfWeekMask.contains(mask, DayOfWeek.WEDNESDAY.value))
        assertEquals(0b1000001, mask)
        mask = DayOfWeekMask.toggle(mask, DayOfWeek.MONDAY.value)
        assertFalse(DayOfWeekMask.contains(mask, DayOfWeek.MONDAY.value))
    }
}
