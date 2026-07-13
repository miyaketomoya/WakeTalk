package com.miyaketomoya.waketalk.alarm

import com.miyaketomoya.waketalk.data.DayOfWeekMask
import java.time.ZonedDateTime

/**
 * 次回発火時刻の計算 (純粋関数。NFR-8 の単体テスト対象)。
 * daysOfWeek: bit0=月 … bit6=日。0 = 繰り返しなし(次に来る同時刻)。
 */
object NextTriggerCalculator {
    fun next(now: ZonedDateTime, hour: Int, minute: Int, daysOfWeek: Int): ZonedDateTime {
        val todayCandidate = now.withHour(hour).withMinute(minute).withSecond(0).withNano(0)
        if (daysOfWeek == 0) {
            return if (todayCandidate.isAfter(now)) todayCandidate else todayCandidate.plusDays(1)
        }
        for (offset in 0..7L) {
            val candidate = todayCandidate.plusDays(offset)
            if (DayOfWeekMask.contains(daysOfWeek, candidate.dayOfWeek.value) &&
                candidate.isAfter(now)
            ) {
                return candidate
            }
        }
        // daysOfWeek != 0 なら 7 日以内に必ず該当曜日がある
        error("unreachable: daysOfWeek=$daysOfWeek")
    }
}
