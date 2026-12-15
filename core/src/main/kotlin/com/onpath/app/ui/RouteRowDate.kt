package com.onpath.app.ui

import com.onpath.strings.*
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import com.onpath.app.time.Clocks

/** A done tour's date on its card: "12. Nov" this year, "12. Nov 2025" another one (Chriss' sketch). */
object RouteRowDate {
    fun text(ms: Long, now: Long = Clocks.nowMs(), zone: TimeZone = TimeZone.getDefault()): String? {
        if (ms <= 0) return null
        fun year(x: Long) = Calendar.getInstance(zone).apply { timeInMillis = x }.get(Calendar.YEAR)
        val pattern = Txt.s(if (year(ms) == year(now)) Res.string.routes_done_date else Res.string.routes_done_date_year)
        return java.text.SimpleDateFormat(pattern, if (Txt.language() == "de") Locale.GERMAN else Locale.ENGLISH)
            .apply { timeZone = zone }.format(java.util.Date(ms))
    }
}
