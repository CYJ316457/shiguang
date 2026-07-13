package com.shiguang.baby.domain.usecase

import java.time.Instant
import java.time.LocalDate
import java.time.Period
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * 相对时间计算 — 以出生日为原点，按自然日/自然月/自然年精确计算展示文案。
 *
 * 特殊节点（精确到日）：
 * - 出生日
 * - 满月（出生满 1 个自然月当天）
 * - 半岁（出生满 6 个自然月当天）
 * - 百天（出生第 100 天）
 * - 周岁 / N 周岁（生日纪念日）
 */
object CalculateRelativeTimeUseCase {

    private val zone: ZoneId = ZoneId.systemDefault()

    /**
     * 计算 deltaDays（拍摄日 - 出生日），按本地日历日差，忽略时分秒。
     */
    fun calculateDeltaDays(takenAt: Long, birthDate: Long): Int {
        val taken = toLocalDate(takenAt)
        val birth = toLocalDate(birthDate)
        return ChronoUnit.DAYS.between(birth, taken).toInt()
    }

    /**
     * 生成相对描述（推荐入口，支持特殊节点与精确到天）。
     */
    fun generateRelativeDescription(takenAt: Long, birthDate: Long): String {
        val taken = toLocalDate(takenAt)
        val birth = toLocalDate(birthDate)
        val deltaDays = ChronoUnit.DAYS.between(birth, taken).toInt()

        when {
            deltaDays == 0 -> return "🎂 出生日"
            deltaDays == 100 -> return "🎉 宝宝百天"
            deltaDays > 0 && isMonthAnniversary(birth, taken, 1) -> return "🌕 宝宝满月"
            deltaDays > 0 && isMonthAnniversary(birth, taken, 6) -> return "✨ 宝宝半岁"
            deltaDays > 0 && isYearAnniversary(birth, taken) -> {
                val years = Period.between(birth, taken).years
                return if (years == 1) "🎂 宝宝周岁" else "🎂 宝宝 ${years} 周岁"
            }
            deltaDays > 0 -> return formatAfterBirth(Period.between(birth, taken))
            else -> return formatBeforeBirth(Period.between(taken, birth))
        }
    }

    /**
     * 兼容旧调用：仅有 deltaDays 时，无法识别满月/周岁等日历节点，
     * 退化为按天数的近似描述（百天/出生日仍可用）。
     */
    fun generateRelativeDescription(deltaDays: Int): String {
        return when {
            deltaDays == 0 -> "🎂 出生日"
            deltaDays == 100 -> "🎉 宝宝百天"
            deltaDays == 30 -> "🌕 宝宝满月" // 近似：无生日上下文时
            deltaDays > 0 -> {
                val years = deltaDays / 365
                val rem = deltaDays % 365
                val months = rem / 30
                val days = rem % 30
                formatParts(years, months, days)
            }
            else -> formatBeforeBirth(-deltaDays)
        }
    }

    private fun formatAfterBirth(period: Period): String {
        val years = period.years
        val months = period.months
        val days = period.days
        return formatParts(years, months, days)
    }

    private fun formatParts(years: Int, months: Int, days: Int): String {
        return when {
            years > 0 && months > 0 && days > 0 -> "宝宝 ${years} 岁 ${months} 个月 ${days} 天"
            years > 0 && months > 0 -> "宝宝 ${years} 岁 ${months} 个月"
            years > 0 && days > 0 -> "宝宝 ${years} 岁 ${days} 天"
            years > 0 -> "宝宝 ${years} 岁"
            months > 0 && days > 0 -> "宝宝 ${months} 个月 ${days} 天"
            months > 0 -> "宝宝 ${months} 个月"
            days > 0 -> "宝宝 ${days} 天"
            else -> "🎂 出生日"
        }
    }

    private fun formatBeforeBirth(period: Period): String {
        val years = period.years
        val months = period.months
        val days = period.days
        return when {
            years > 0 && months > 0 && days > 0 -> "宝宝出生前 ${years} 岁 ${months} 个月 ${days} 天"
            years > 0 && months > 0 -> "宝宝出生前 ${years} 岁 ${months} 个月"
            years > 0 && days > 0 -> "宝宝出生前 ${years} 岁 ${days} 天"
            years > 0 -> "宝宝出生前 ${years} 岁"
            months > 0 && days > 0 -> "宝宝出生前 ${months} 个月 ${days} 天"
            months > 0 -> "宝宝出生前 ${months} 个月"
            days > 0 -> "宝宝出生前 ${days} 天"
            else -> "🎂 出生日"
        }
    }

    private fun formatBeforeBirth(absDays: Int): String {
        // 仅有 deltaDays 时没有日期上下文，按 30 天近似拆分。
        val months = absDays / 30
        val days = absDays % 30
        return when {
            months > 0 && days > 0 -> "宝宝出生前 ${months} 个月 ${days} 天"
            months > 0 -> "宝宝出生前 ${months} 个月"
            else -> "宝宝出生前 ${days} 天"
        }
    }

    /** 是否恰好满 N 个自然月（按日历，处理 1/31→2/28 等） */
    private fun isMonthAnniversary(birth: LocalDate, taken: LocalDate, months: Int): Boolean {
        val target = birth.plusMonths(months.toLong())
        return taken == target
    }

    /** 是否生日纪念日（满整年，且不是出生日本身） */
    private fun isYearAnniversary(birth: LocalDate, taken: LocalDate): Boolean {
        if (taken <= birth) return false
        val period = Period.between(birth, taken)
        return period.years >= 1 && period.months == 0 && period.days == 0
    }

    private fun toLocalDate(millis: Long): LocalDate {
        return Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
    }

    /**
     * 时间轴节点用短标签（单行），去掉「宝宝」前缀。
     * 例如："5个月15天" / "满月" / "出生前14天"
     */
    fun timelineAgeLines(relativeDescription: String): List<String> {
        val raw = relativeDescription
            .replace("🎂 ", "")
            .replace("🎉 ", "")
            .replace("🌕 ", "")
            .replace("✨ ", "")
            .trim()

        when {
            raw == "出生日" -> return listOf("出生日")
            raw == "宝宝百天" || raw == "百天" -> return listOf("百天")
            raw == "宝宝满月" || raw == "满月" -> return listOf("满月")
            raw == "宝宝半岁" || raw == "半岁" -> return listOf("半岁")
            raw.contains("周岁") -> {
                val n = Regex("""(\d+)\s*周岁""").find(raw)?.groupValues?.getOrNull(1)
                return if (n != null) listOf("${n}周岁") else listOf("周岁")
            }
        }

        if (raw.startsWith("宝宝出生前") || raw.startsWith("出生前")) {
            val days = Regex("""(\d+)\s*天""").find(raw)?.groupValues?.getOrNull(1)
            val months = Regex("""(\d+)\s*个月""").find(raw)?.groupValues?.getOrNull(1)
            return when {
                months != null && days != null -> listOf("出生前${months}个月${days}天")
                months != null -> listOf("出生前${months}个月")
                days != null -> listOf("出生前${days}天")
                else -> listOf("出生前")
            }
        }

        val body = raw.removePrefix("宝宝").trim()
        val years = Regex("""(\d+)\s*岁""").find(body)?.groupValues?.getOrNull(1)
        val months = Regex("""(\d+)\s*个月""").find(body)?.groupValues?.getOrNull(1)
        val days = Regex("""(\d+)\s*天""").find(body)?.groupValues?.getOrNull(1)
        val parts = mutableListOf<String>()
        if (years != null) parts += "${years}岁"
        if (months != null) parts += "${months}个月"
        if (days != null) parts += "${days}天"
        return listOf(
            when {
                parts.isEmpty() -> body.ifBlank { "—" }
                else -> parts.joinToString("")
            }
        )
    }

    fun compareByTimeline(a: Int, b: Int): Int = b.compareTo(a)
}
