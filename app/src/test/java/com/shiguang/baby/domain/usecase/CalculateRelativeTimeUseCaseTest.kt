package com.shiguang.baby.domain.usecase

import kotlin.test.Test
import kotlin.test.assertEquals
import java.util.Calendar

class CalculateRelativeTimeUseCaseTest {

    private fun day(year: Int, month: Int, day: Int, hour: Int = 12): Long {
        return Calendar.getInstance().apply {
            set(year, month, day, hour, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    private val birthDate: Long = day(2024, Calendar.JANUARY, 15)

    @Test
    fun birthDay_deltaIsZero() {
        val takenAt = day(2024, Calendar.JANUARY, 15, 10)
        assertEquals(0, CalculateRelativeTimeUseCase.calculateDeltaDays(takenAt, birthDate))
    }

    @Test
    fun birthDay_description() {
        assertEquals(
            "🎂 出生日",
            CalculateRelativeTimeUseCase.generateRelativeDescription(birthDate, birthDate)
        )
    }

    @Test
    fun fullMoon_oneCalendarMonth() {
        val taken = day(2024, Calendar.FEBRUARY, 15)
        assertEquals(
            "🌕 宝宝满月",
            CalculateRelativeTimeUseCase.generateRelativeDescription(taken, birthDate)
        )
    }

    @Test
    fun hundredDays() {
        // 2024-01-15 + 100 days = 2024-04-24
        val taken = day(2024, Calendar.APRIL, 24)
        assertEquals(100, CalculateRelativeTimeUseCase.calculateDeltaDays(taken, birthDate))
        assertEquals(
            "🎉 宝宝百天",
            CalculateRelativeTimeUseCase.generateRelativeDescription(taken, birthDate)
        )
    }

    @Test
    fun firstBirthday_zhouSui() {
        val taken = day(2025, Calendar.JANUARY, 15)
        assertEquals(
            "🎂 宝宝周岁",
            CalculateRelativeTimeUseCase.generateRelativeDescription(taken, birthDate)
        )
    }

    @Test
    fun secondBirthday() {
        val taken = day(2026, Calendar.JANUARY, 15)
        assertEquals(
            "🎂 宝宝 2 周岁",
            CalculateRelativeTimeUseCase.generateRelativeDescription(taken, birthDate)
        )
    }

    @Test
    fun halfYear() {
        val taken = day(2024, Calendar.JULY, 15)
        assertEquals(
            "✨ 宝宝半岁",
            CalculateRelativeTimeUseCase.generateRelativeDescription(taken, birthDate)
        )
    }

    @Test
    fun preciseToDay_afterBirth() {
        // 2024-01-15 -> 2024-03-20 = 2 months 5 days
        val taken = day(2024, Calendar.MARCH, 20)
        assertEquals(
            "宝宝 2 个月 5 天",
            CalculateRelativeTimeUseCase.generateRelativeDescription(taken, birthDate)
        )
    }

    @Test
    fun preciseYearsMonthsDays() {
        // 2024-01-15 -> 2026-04-20 = 2 years 3 months 5 days
        val taken = day(2026, Calendar.APRIL, 20)
        assertEquals(
            "宝宝 2 岁 3 个月 5 天",
            CalculateRelativeTimeUseCase.generateRelativeDescription(taken, birthDate)
        )
    }

    @Test
    fun beforeBirth_days() {
        val taken = day(2023, Calendar.DECEMBER, 16)
        assertEquals(
            "宝宝出生前 30 天",
            CalculateRelativeTimeUseCase.generateRelativeDescription(taken, birthDate)
        )
    }

    @Test
    fun beforeBirth_usesCalendarMonthsAndDays() {
        // 2023-07-02 -> 2024-01-15 = 197 days = 6 calendar months 13 days
        val taken = day(2023, Calendar.JULY, 2)
        assertEquals(
            "宝宝出生前 6 个月 13 天",
            CalculateRelativeTimeUseCase.generateRelativeDescription(taken, birthDate)
        )
    }

    @Test
    fun compareTimeline_descending() {
        assertEquals(1, CalculateRelativeTimeUseCase.compareByTimeline(100, 200))
    }
}
