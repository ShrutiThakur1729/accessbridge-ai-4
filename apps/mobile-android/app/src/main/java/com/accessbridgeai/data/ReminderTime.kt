package com.accessbridgeai.data

import java.text.SimpleDateFormat
import java.text.ParsePosition
import java.util.Date
import java.util.Locale
import java.util.TimeZone

object ReminderTime {
    fun parseLocal(value:String, zone:String):Long {
        require(zone in TimeZone.getAvailableIDs()) { "Choose a valid timezone." }
        val format=SimpleDateFormat("yyyy-MM-dd HH:mm",Locale.ROOT).apply {timeZone=TimeZone.getTimeZone(zone);isLenient=false}
        val position=ParsePosition(0)
        val date=format.parse(value,position)
        require(date!=null && position.index==value.length && format.format(date)==value) { "Use YYYY-MM-DD HH:mm and a valid local time." }
        for(delta in listOf(-7200000L,-3600000L,-1800000L,1800000L,3600000L,7200000L))
            require(format.format(Date(date.time+delta))!=value) { "This time occurs twice during a clock change. Choose an unambiguous time." }
        return date.time
    }
    fun iso(millis:Long)=SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'",Locale.ROOT).apply {timeZone=TimeZone.getTimeZone("UTC")}.format(Date(millis))
    fun parseInstant(value:String):Long = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX",Locale.ROOT).apply {isLenient=false}
        .parse(value.replace(Regex("\\.\\d+(?=Z|[+-])"),""))!!.time
    fun display(value:String,zone:String)=SimpleDateFormat("yyyy-MM-dd HH:mm",Locale.getDefault()).apply {timeZone=TimeZone.getTimeZone(zone)}.format(Date(parseInstant(value)))
}
