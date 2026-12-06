package com.abrothers.swiftclock
import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalTime
import java.time.ZonedDateTime
internal object AlarmPrefs {
    fun textMode(c:Context)=c.getSharedPreferences("alarm_ui",0).getBoolean("text",false)
    fun setTextMode(c:Context,on:Boolean){c.getSharedPreferences("alarm_ui",0).edit().putBoolean("text",on).apply()}
}
internal object AlarmStore {
    private fun p(c:Context)=c.getSharedPreferences("alarm",0)
    private fun token(c:Context,id:Int,snooze:Boolean,flags:Int):PendingIntent?{
        val i=Intent(c,AlarmReceiver::class.java).setData(Uri.parse((if(snooze)"alarm://snooze/" else "alarm://ring/")+id)).putExtra("id",id).putExtra("snooze",snooze)
        return PendingIntent.getBroadcast(c,if(snooze)id+100000 else id,i,flags or PendingIntent.FLAG_IMMUTABLE)
    }
    private fun cancel(c:Context,id:Int,snooze:Boolean){
        token(c,id,snooze,PendingIntent.FLAG_NO_CREATE)?.let{c.getSystemService(AlarmManager::class.java).cancel(it);it.cancel()}
    }
    fun all(c:Context):List<JSONObject>{
        val arr=runCatching{JSONArray(p(c).getString("alarms","[]"))}.getOrDefault(JSONArray())
        return (0 until arr.length()).mapNotNull{arr.optJSONObject(it)}.sortedWith(compareBy({it.optInt("h")},{it.optInt("m")},{it.optInt("s")},{it.optInt("id")}))
    }
    fun get(c:Context,id:Int):JSONObject?=all(c).firstOrNull{it.optInt("id")==id}
    private fun write(c:Context,list:List<JSONObject>){p(c).edit().putString("alarms",JSONArray(list).toString()).apply()}
    fun save(c:Context,a:JSONObject){
        if(a.optInt("id",0)==0){val n=p(c).getInt("next",1);a.put("id",n);p(c).edit().putInt("next",n+1).apply()}
        write(c,all(c).filter{it.optInt("id")!=a.getInt("id")}+a)
        cancel(c,a.getInt("id"),true)
        schedule(c,a)
    }
    fun delete(c:Context,id:Int){
        cancel(c,id,false);cancel(c,id,true)
        write(c,all(c).filter{it.optInt("id")!=id})
    }
    fun setOn(c:Context,id:Int,on:Boolean){
        val a=get(c,id)?:return
        a.put("on",on)
        write(c,all(c).filter{it.optInt("id")!=id}+a)
        if(!on)cancel(c,id,true)
        schedule(c,a)
    }
    fun next(a:JSONObject,now:ZonedDateTime):ZonedDateTime{
        val days=a.optInt("days");val time=LocalTime.of(a.getInt("h"),a.getInt("m"),a.getInt("s"))
        for(d in 0L..7L){val day=now.toLocalDate().plusDays(d);val t=ZonedDateTime.of(day,time,now.zone);if(t.isAfter(now)&&(days==0||days and (1 shl (day.dayOfWeek.value%7))!=0))return t}
        return now.plusDays(1)
    }
    fun schedule(c:Context,a:JSONObject){
        val id=a.getInt("id")
        if(!a.optBoolean("on",true)){cancel(c,id,false);return}
        val pending=token(c,id,false,PendingIntent.FLAG_UPDATE_CURRENT)?:return
        ExactDelivery.arm(c,c.getSystemService(AlarmManager::class.java),next(a,ZonedDateTime.now()).toInstant().toEpochMilli(),pending)
    }
    fun scheduleAll(c:Context){for(a in all(c))if(a.optBoolean("on",true))schedule(c,a)}
    fun snooze(c:Context,a:JSONObject,left:Int){
        val id=a.getInt("id")
        val pending=PendingIntent.getBroadcast(c,id+100000,Intent(c,AlarmReceiver::class.java).setData(Uri.parse("alarm://snooze/"+id)).putExtra("id",id).putExtra("snooze",true).putExtra("left",left),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        ExactDelivery.arm(c,c.getSystemService(AlarmManager::class.java),System.currentTimeMillis()+a.optInt("snoozeMin",5).coerceAtLeast(1)*60000L,pending)
    }
}
class AlarmReceiver:BroadcastReceiver(){
    override fun onReceive(c:Context,i:Intent){
        val id=i.getIntExtra("id",0)
        val a=AlarmStore.get(c,id)?:return
        val snooze=i.getBooleanExtra("snooze",false)
        if(!snooze&&!a.optBoolean("on",true))return
        val left=if(snooze)i.getIntExtra("left",0) else if(a.optBoolean("snooze",false))a.optInt("times",1) else 0
        try{val service=Intent(c,AlarmService::class.java).putExtra("id",id).putExtra("left",left).putExtra("repeat",a.optInt("repeat",1)).putExtra("tone",a.optString("tone"));if(Build.VERSION.SDK_INT>=26)c.startForegroundService(service) else c.startService(service)}catch(e:Exception){Diagnostics.error(c,"Alarm start",e)}
        if(!snooze){if(a.optInt("days")==0)AlarmStore.setOn(c,id,false) else AlarmStore.schedule(c,a)}
    }
}
class AlarmService:Service(){
    companion object{const val STOP="com.abrothers.swiftclock.STOP_ALARM";const val CHANNEL="alarm_ring"}
    private var player:MediaPlayer?=null
    private var left=0
    private var alarmId=0
    private var snoozeLeft=0
    private var tone:Uri=RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
    private var lock:PowerManager.WakeLock?=null
    override fun onBind(i:Intent?):IBinder?=null
    private fun open(u:Uri):MediaPlayer?=try{MediaPlayer().apply{setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());setDataSource(this@AlarmService,u)}}catch(e:Exception){Diagnostics.error(this,"Alarm ringtone $u",e);null}
    override fun onStartCommand(i:Intent?,f:Int,id:Int):Int{
        if(i?.action==STOP){finish();return START_NOT_STICKY}
        left=(i?.getIntExtra("repeat",1)?:1).coerceAtLeast(1)
        alarmId=i?.getIntExtra("id",0)?:0
        snoozeLeft=i?.getIntExtra("left",0)?:0
        player?.let{try{it.stop()}catch(_:Exception){};it.release()};player=null
        tone=RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
        i?.getStringExtra("tone")?.takeIf{it.isNotBlank()}?.let{tone=Uri.parse(it)}
        val nm=getSystemService(NotificationManager::class.java)
        if(Build.VERSION.SDK_INT>=26)nm.createNotificationChannel(NotificationChannel(CHANNEL,"Alarm",NotificationManager.IMPORTANCE_HIGH).apply{setSound(null,null)})
        val stop=PendingIntent.getService(this,612,Intent(this,AlarmService::class.java).setAction(STOP),PendingIntent.FLAG_IMMUTABLE)
        val open=PendingIntent.getActivity(this,613,Intent(this,MainActivity::class.java),PendingIntent.FLAG_IMMUTABLE)
        @Suppress("DEPRECATION")
        val builder=if(Build.VERSION.SDK_INT>=26)Notification.Builder(this,CHANNEL) else Notification.Builder(this).setPriority(Notification.PRIORITY_HIGH)
        val n=builder.setSmallIcon(R.drawable.ic_clock).setContentTitle("Alarm").setContentText("Tap Stop to dismiss").setOngoing(true).setCategory(Notification.CATEGORY_ALARM).setContentIntent(open).addAction(Notification.Action.Builder(Icon.createWithResource(this,R.drawable.ic_clock),"Stop",stop).build()).build()
        if(Build.VERSION.SDK_INT>=29)startForeground(612,n,ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK) else startForeground(612,n)
        lock?.let{if(it.isHeld)it.release()}
        lock=getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"swiftclock:alarm").apply{acquire(15*60000L)}
        ring();return START_NOT_STICKY
    }
    private fun ring(){
        if(left<=0){finish();return}
        left--
        val mp=open(tone)?:open(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM))
        if(mp==null){finish();return}
        player=mp
        mp.setOnCompletionListener{it.release();if(player===it)player=null;ring()}
        mp.setOnErrorListener{it,_,_->it.release();if(player===it)player=null;finish();true}
        mp.setOnPreparedListener{it.start()}
        try{mp.prepareAsync()}catch(e:Exception){Diagnostics.error(this,"Alarm prepare",e);finish()}
    }
    private fun finish(){
        if(snoozeLeft>0&&alarmId!=0){val remaining=snoozeLeft;snoozeLeft=0;try{AlarmStore.get(this,alarmId)?.let{AlarmStore.snooze(this,it,remaining-1)}}catch(e:Exception){Diagnostics.error(this,"Alarm snooze",e)}}
        left=0;player?.let{try{it.stop()}catch(_:Exception){};it.release()};player=null
        lock?.let{if(it.isHeld)it.release()};lock=null
        stopForeground(STOP_FOREGROUND_REMOVE);stopSelf()
    }
    override fun onDestroy(){player?.release();player=null;lock?.let{if(it.isHeld)it.release()};super.onDestroy()}
}
