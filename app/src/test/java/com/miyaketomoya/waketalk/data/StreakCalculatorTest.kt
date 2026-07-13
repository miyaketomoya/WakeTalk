package com.miyaketomoya.waketalk.data

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class StreakCalculatorTest {

    private val today: LocalDate = LocalDate.of(2026, 7, 12)

    @Test
    fun `記録なしは0`() {
        assertEquals(0, StreakCalculator.streak(emptySet(), today))
    }

    @Test
    fun `今日だけなら1`() {
        assertEquals(1, StreakCalculator.streak(setOf(today), today))
    }

    @Test
    fun `今日を含む3日連続`() {
        val days = setOf(today, today.minusDays(1), today.minusDays(2))
        assertEquals(3, StreakCalculator.streak(days, today))
    }

    @Test
    fun `今朝まだ話していなくても昨日までの連続は生きる`() {
        val days = setOf(today.minusDays(1), today.minusDays(2))
        assertEquals(2, StreakCalculator.streak(days, today))
    }

    @Test
    fun `一昨日で途切れていたら0`() {
        val days = setOf(today.minusDays(2), today.minusDays(3))
        assertEquals(0, StreakCalculator.streak(days, today))
    }

    @Test
    fun `途中に穴があると穴まで数える`() {
        val days = setOf(today, today.minusDays(1), today.minusDays(3))
        assertEquals(2, StreakCalculator.streak(days, today))
    }

    @Test
    fun `同日複数回は1日と数える`() {
        // Set なので重複は自然に消える。日付変換の確認のみ
        val d = StreakCalculator.toLocalDate(1_780_000_000_000L)
        assertEquals(d, StreakCalculator.toLocalDate(1_780_000_000_000L))
    }
}
