package com.shiguang.baby.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * 跟随 ShiGuangTheme 深/浅配色的日期选择对话框。
 * 替代平台 android.app.DatePickerDialog（后者跟随 Activity 的 XML 主题，
 * 深色模式下会弹出一个浅色日历）。
 *
 * 日期语义为「本地日历日」：进出参数均为本地时区毫秒时间戳，
 * 回调与 Calendar 约定一致（month 为 0 基），由调用方决定时分秒的处理
 * （设置页归零 00:00，编辑弹层保留原时刻）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShiGuangDatePickerDialog(
    title: String,
    initialDateMillis: Long,
    onDismiss: () -> Unit,
    onConfirm: (year: Int, month: Int, dayOfMonth: Int) -> Unit
) {
    val state = rememberDatePickerState(
        initialSelectedDateMillis = localMillisToUtcDayMillis(initialDateMillis)
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                val utcMillis = state.selectedDateMillis
                    ?: localMillisToUtcDayMillis(initialDateMillis)
                val date = utcDayMillisToLocalDate(utcMillis)
                onConfirm(date.year, date.monthValue - 1, date.dayOfMonth)
            }) { Text("确定") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    ) {
        Column(horizontalAlignment = Alignment.Start) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(start = 24.dp, top = 16.dp, bottom = 8.dp)
            )
            DatePicker(state = state)
        }
    }
}

private const val MILLIS_PER_DAY = 86_400_000L

/** 本地时区某时刻 → 该本地日历日在 UTC 零点的时间戳（Material3 DatePicker 的内部表示） */
private fun localMillisToUtcDayMillis(millis: Long): Long =
    Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay() * MILLIS_PER_DAY

/** UTC 零点时间戳 → 本地语义的日历日 */
private fun utcDayMillisToLocalDate(utcMillis: Long): LocalDate =
    Instant.ofEpochMilli(utcMillis).atZone(ZoneOffset.UTC).toLocalDate()
