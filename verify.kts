/**
 * 拾光 - 核心业务逻辑验证脚本
 *
 * 运行方式: 在项目根目录执行
 *   kotlinc -script verify.kts
 *
 * 或者手动验证以下输出是否与预期一致
 */

// 模拟相对时间计算
fun calculateDeltaDays(takenAt: Long, birthDate: Long): Int {
    val takenCal = java.util.Calendar.getInstance().apply { timeInMillis = takenAt }
    val birthCal = java.util.Calendar.getInstance().apply { timeInMillis = birthDate }
    val takenDay = takenCal.get(java.util.Calendar.DAY_OF_YEAR)
    val takenYear = takenCal.get(java.util.Calendar.YEAR)
    val birthDay = birthCal.get(java.util.Calendar.DAY_OF_YEAR)
    val birthYear = birthCal.get(java.util.Calendar.YEAR)
    return (takenYear - birthYear) * 365 + (takenDay - birthDay)
}

fun generateRelativeDescription(deltaDays: Int): String = when {
    deltaDays == 0 -> "🎂 出生日"
    deltaDays > 0 -> formatAfterBirth(deltaDays)
    else -> formatBeforeBirth(deltaDays)
}

fun formatAfterBirth(deltaDays: Int): String {
    val years = deltaDays / 365
    val remainingDays = deltaDays % 365
    val months = remainingDays / 30
    val days = remainingDays % 30
    return when {
        years > 0 && months > 0 -> "宝宝 ${years} 岁 ${months} 个月"
        years > 0 -> "宝宝 ${years} 岁"
        months > 0 -> "宝宝 ${months} 个月"
        days == 0 -> "宝宝 1 天"
        else -> "宝宝 ${days} 天"
    }
}

fun formatBeforeBirth(deltaDays: Int): String {
    val absDays = kotlin.math.abs(deltaDays)
    val months = (absDays + 29) / 30
    return "宝宝 -${months} 个月"
}

// ======== 测试用例 ========

var passed = 0
var failed = 0

fun test(name: String, actual: String, expected: String) {
    if (actual == expected) {
        println("  ✅ $name")
        passed++
    } else {
        println("  ❌ $name")
        println("      期望: $expected")
        println("      实际: $actual")
        failed++
    }
}

println("========== 拾光 核心逻辑验证 ==========")
println()

// 1. 出生当天
println("【出生当天】")
test("deltaDays = 0", generateRelativeDescription(0), "🎂 出生日")

// 2. 出生后
println("\n【出生后】")
test("2年3个月 (820天)", generateRelativeDescription(820), "宝宝 2 岁 3 个月")
test("1年 (365天)", generateRelativeDescription(365), "宝宝 1 岁")
test("3个月 (90天)", generateRelativeDescription(90), "宝宝 3 个月")
test("10天", generateRelativeDescription(10), "宝宝 10 天")
test("18年 (6570天)", generateRelativeDescription(6570), "宝宝 18 岁")

// 3. 出生前
println("\n【出生前】")
test("3个月前 (-90天)", generateRelativeDescription(-90), "宝宝 -3 个月")
test("1天前 (-1天)", generateRelativeDescription(-1), "宝宝 -1 个月")
test("6个月前 (-180天)", generateRelativeDescription(-180), "宝宝 -6 个月")

// 4. deltaDays 计算
println("\n【deltaDays 计算】")
val cal = java.util.Calendar.getInstance()
cal.set(2024, 0, 15, 0, 0, 0) // 2024-01-15
val birthDate = cal.timeInMillis

cal.set(2024, 0, 15, 10, 0, 0) // 2024-01-15 10:00
val sameDay = cal.timeInMillis
test("同日 deltaDays", calculateDeltaDays(sameDay, birthDate).toString(), "0")

cal.set(2024, 3, 15, 0, 0, 0) // 2024-04-15
val after3m = cal.timeInMillis
test("3个月后 deltaDays", calculateDeltaDays(after3m, birthDate).toString(), "90")

cal.set(2023, 9, 15, 0, 0, 0) // 2023-10-15
val before3m = cal.timeInMillis
test("3个月前 deltaDays", calculateDeltaDays(before3m, birthDate).toString(), "-90")

// 5. 排序逻辑
println("\n【排序逻辑】")
val items = listOf(200, 100, 0, -30, -90)
val sorted = items.sortedByDescending { it }
test("降序排列", sorted.joinToString(), "200, 100, 0, -30, -90")

println()
println("========== 结果 ==========")
println("通过: $passed  失败: $failed  总计: ${passed + failed}")
if (failed > 0) {
    println("❌ 有测试失败！")
} else {
    println("✅ 全部通过！")
}