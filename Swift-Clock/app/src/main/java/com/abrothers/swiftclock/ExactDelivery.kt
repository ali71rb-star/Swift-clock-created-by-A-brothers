package com.abrothers.swiftclock
import android.app.*
import android.content.*
internal object ExactDelivery {
    fun arm(c:Context,a:AlarmManager,time:Long,operation:PendingIntent){
        val show=PendingIntent.getActivity(c,601,Intent(c,MainActivity::class.java),PendingIntent.FLAG_IMMUTABLE)
        try { a.setAlarmClock(AlarmManager.AlarmClockInfo(time,show),operation) }
        catch(e:RuntimeException){Diagnostics.error(c,"Alarm clock mode failed, trying exact while idle",e);a.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,time,operation)}
    }
}
