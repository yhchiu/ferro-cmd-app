package dev.ferro.commander

import android.content.Context
import android.text.format.DateFormat
import android.text.format.DateUtils
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

fun formatNumber(value: Long, locale: Locale = Locale.getDefault()): String =
    NumberFormat.getIntegerInstance(locale).format(value)

fun formatNumber(value: Int, locale: Locale = Locale.getDefault()): String =
    NumberFormat.getIntegerInstance(locale).format(value)

fun formatBytes(size: Long, locale: Locale = Locale.getDefault()): String {
    if (size < 1024) return "${NumberFormat.getIntegerInstance(locale).format(size)} B"
    val formatter = NumberFormat.getNumberInstance(locale).apply {
        minimumFractionDigits = 1
        maximumFractionDigits = 1
    }
    var number = size.toDouble()
    for (unit in listOf("KB", "MB", "GB", "TB")) {
        number /= 1024
        if (number < 1024 || unit == "TB") return "${formatter.format(number)} $unit"
    }
    return ""
}

fun formatDate(context: Context, time: Long, zone: ZoneId = ZoneId.systemDefault()): String {
    if (time <= 0) return context.getString(R.string.date_unknown)
    val locale = context.activeLocale()
    val is24Hour = DateFormat.is24HourFormat(context)
    val instant = Instant.ofEpochMilli(time).atZone(zone)
    if (DateUtils.isToday(time)) {
        val pattern = DateFormat.getBestDateTimePattern(locale, if (is24Hour) "Hm" else "hm")
        val timeText = DateTimeFormatter.ofPattern(pattern, locale).format(instant)
        return context.getString(R.string.date_today_time, timeText)
    }
    val pattern = DateFormat.getBestDateTimePattern(locale, if (is24Hour) "yyyyMdHm" else "yyyyMdhm")
    return DateTimeFormatter.ofPattern(pattern, locale).format(instant)
}

fun formatDateTimeSeconds(context: Context, time: Long, zone: ZoneId = ZoneId.systemDefault()): String {
    if (time <= 0) return context.getString(R.string.time_unknown)
    val locale = context.activeLocale()
    val is24Hour = DateFormat.is24HourFormat(context)
    val pattern = DateFormat.getBestDateTimePattern(locale, if (is24Hour) "yyyyMdHms" else "yyyyMdhms")
    return DateTimeFormatter.ofPattern(pattern, locale).format(Instant.ofEpochMilli(time).atZone(zone))
}

@Composable
fun dateText(time: Long): String = formatDate(LocalContext.current, time)

@Composable
fun dateTimeSecondsText(time: Long): String = formatDateTimeSeconds(LocalContext.current, time)

@Composable
fun bytes(size: Long): String = formatBytes(size, LocalContext.current.activeLocale())

@Composable
fun numberText(value: Long): String = formatNumber(value, LocalContext.current.activeLocale())
