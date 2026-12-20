package com.abrothers.swiftclock
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
internal object Recovery {
    fun ensure(c:Context){
        val js=c.getSystemService(JobScheduler::class.java)?:return
        try {
            if(js.getPendingJob(791)==null) js.schedule(JobInfo.Builder(791,ComponentName(c,RecoveryJob::class.java)).setPeriodic(3600000L,900000L).setPersisted(true).build())
        }catch(e:Exception){Diagnostics.error(c,"Background watchdog setup",e)}
    }
}
class RecoveryJob:JobService(){
    override fun onStartJob(params:JobParameters):Boolean {
        BatteryLog.sample(this,"Hourly watchdog")
        try { Scheduler.recover(this) }catch(e:Exception){Diagnostics.error(this,"Background watchdog",e)}
        try { BatteryTalk.sync(this);AlarmStore.scheduleAll(this) }catch(e:Exception){Diagnostics.error(this,"Alarm watchdog",e)}
        return false
    }
    override fun onStopJob(params:JobParameters)=true
}
