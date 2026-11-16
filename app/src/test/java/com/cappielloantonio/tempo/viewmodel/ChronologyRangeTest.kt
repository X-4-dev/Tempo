package com.cappielloantonio.tempo.viewmodel

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Calendar
import java.util.GregorianCalendar
import java.util.Locale
import java.util.TimeZone

/** The top songs' periods: a week, four weeks and 52 weeks back from now, whatever the date. */
class ChronologyRangeTest {
    private val day = 24 * 60 * 60 * 1000L

    private fun at(year: Int, month: Int, dayOfMonth: Int, locale: Locale = Locale.US): Calendar =
        GregorianCalendar(TimeZone.getTimeZone("UTC"), locale).apply {
            clear()
            set(year, month, dayOfMonth, 12, 0, 0)
        }

    private fun daysBack(period: Int, now: Calendar): Long {
        val range = HomeViewModel.chronologyRange(period, now)
        // Open at the top: a play made after the list was asked for counts when the list answers again
        assertEquals(Long.MAX_VALUE, range[0])
        return (now.timeInMillis - range[1]) / day
    }

    @Test
    fun anOrdinaryDayCountsBackAWeekFourWeeksAndAYear() {
        val now = at(2026, Calendar.JUNE, 17)
        assertEquals(7L, daysBack(0, now))
        assertEquals(28L, daysBack(1, now))
        assertEquals(364L, daysBack(2, now))
    }

    // In the US the week holding 1 January is week 1, so 30 December 2026 is week 1 while its year
    // is still 2026: "week 1 minus 1" of 2026 was the end of 2025, and last week ran back 53 weeks
    @Test
    fun theLastDaysOfDecemberCountBackTheSame() {
        val now = at(2026, Calendar.DECEMBER, 30)
        assertEquals(1, now.get(Calendar.WEEK_OF_YEAR))
        assertEquals(7L, daysBack(0, now))
        assertEquals(28L, daysBack(1, now))
        assertEquals(364L, daysBack(2, now))
    }

    @Test
    fun theFirstDaysOfJanuaryCountBackIntoTheYearBefore() {
        val now = at(2027, Calendar.JANUARY, 2, Locale.GERMANY)
        assertEquals(7L, daysBack(0, now))
        assertEquals(28L, daysBack(1, now))
    }

    @Test
    fun theCallersCalendarIsLeftAsItWas() {
        val now = at(2026, Calendar.JUNE, 17)
        val before = now.timeInMillis
        HomeViewModel.chronologyRange(2, now)
        assertEquals(before, now.timeInMillis)
    }
}
