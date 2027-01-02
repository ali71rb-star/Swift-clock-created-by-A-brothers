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
import android.media.VolumeProvider
import android.media.AudioManager
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.IBinder
import android.os.PowerManager
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalTime
import java.time.ZonedDateTime
internal object AlarmPrefs {
    fun enabled(c:Context)=c.getSharedPreferences("alarm_ui",0).getBoolean("alarm_on",true)
    fun setEnabled(c:Context,on:Boolean){c.getSharedPreferences("alarm_ui",0).edit().putBoolean("alarm_on",on).apply()}
    fun textMode(c:Context)=c.getSharedPreferences("alarm_ui",0).getBoolean("text",false)
    fun setTextMode(c:Context,on:Boolean){c.getSharedPreferences("alarm_ui",0).edit().putBoolean("text",on).apply()}
    fun boost(c:Context)=c.getSharedPreferences("alarm_ui",0).getBoolean("boost",false)
    fun popup(c:Context)=c.getSharedPreferences("alarm_ui",0).getBoolean("popup",true)
    fun volumeStop(c:Context)=c.getSharedPreferences("alarm_ui",0).getBoolean("volume_stop",false)||!popup(c)
    fun volumeAction(c:Context)=c.getSharedPreferences("alarm_ui",0).getString("volume_action","stop")?:"stop"
    fun save(c:Context,boost:Boolean,popup:Boolean,volumeStop:Boolean,action:String){c.getSharedPreferences("alarm_ui",0).edit().putBoolean("boost",boost).putBoolean("popup",popup).putBoolean("volume_stop",volumeStop).putString("volume_action",action).apply()}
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
    fun scheduleAll(c:Context){
        if(!AlarmPrefs.enabled(c)){for(a in all(c)){cancel(c,a.getInt("id"),false);cancel(c,a.getInt("id"),true)};return}
        for(a in all(c))if(a.optBoolean("on",true))schedule(c,a)
    }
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
        BatteryLog.sample(c,"Alarm fired","id=$id"+if(snooze)" repeat" else "")
        try{val service=Intent(c,AlarmService::class.java).putExtra("id",id).putExtra("left",left).putExtra("repeat",a.optInt("repeat",1)).putExtra("tone",a.optString("tone"));if(Build.VERSION.SDK_INT>=26)c.startForegroundService(service) else c.startService(service)}catch(e:Exception){Diagnostics.error(c,"Alarm start",e)}
        if(!snooze){if(a.optInt("days")==0)AlarmStore.setOn(c,id,false) else AlarmStore.schedule(c,a)}
    }
}
class AlarmService:Service(){
    companion object{const val STOP="com.abrothers.swiftclock.STOP_ALARM";const val STOPDAY="com.abrothers.swiftclock.STOP_ALARM_DAY";const val ENDED="com.abrothers.swiftclock.ALARM_ENDED";@Volatile var ringing=false;const val CHANNEL="alarm_ring"}
    private var player:MediaPlayer?=null
    private var left=0
    private var alarmId=0
    private var snoozeLeft=0
    private var tone:Uri=RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
    private var lock:PowerManager.WakeLock?=null
    private var savedVolume=-1
    private var session:MediaSession?=null
    private var startedAt=0L
    private var ignoreUntil=0L
    private val volumeReceiver=object:BroadcastReceiver(){override fun onReceive(c:Context,i:Intent){if(System.currentTimeMillis()>ignoreUntil)handler.post{volumeKey()}}}
    private var volumeRegistered=false
    private val handler=Handler(Looper.getMainLooper())
    override fun onBind(i:Intent?):IBinder?=null
    private fun open(u:Uri):MediaPlayer?=try{MediaPlayer().apply{setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());setDataSource(this@AlarmService,u)}}catch(e:Exception){Diagnostics.error(this,"Alarm ringtone $u",e);null}
    override fun onStartCommand(i:Intent?,f:Int,id:Int):Int{
        if(i?.action==STOP){finish();return START_NOT_STICKY}
        if(i?.action==STOPDAY){snoozeLeft=0;finish();return START_NOT_STICKY}
        left=(i?.getIntExtra("repeat",1)?:1).coerceAtLeast(1)
        alarmId=i?.getIntExtra("id",0)?:0
        snoozeLeft=i?.getIntExtra("left",0)?:0
        player?.let{try{it.stop()}catch(_:Exception){};it.release()};player=null
        tone=RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
        i?.getStringExtra("tone")?.takeIf{it.isNotBlank()}?.let{tone=Uri.parse(it)}
        val nm=getSystemService(NotificationManager::class.java)
        if(Build.VERSION.SDK_INT>=26)nm.createNotificationChannel(NotificationChannel(CHANNEL,"Alarm",NotificationManager.IMPORTANCE_HIGH).apply{setSound(null,null)})
        val stop=PendingIntent.getService(this,612,Intent(this,AlarmService::class.java).setAction(STOP),PendingIntent.FLAG_IMMUTABLE)
        val stopDay=PendingIntent.getService(this,614,Intent(this,AlarmService::class.java).setAction(STOPDAY),PendingIntent.FLAG_IMMUTABLE)
        val popup=AlarmPrefs.popup(this)
        val ringScreen=Intent(this,AlarmRingActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val open=PendingIntent.getActivity(this,613,ringScreen,PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        @Suppress("DEPRECATION")
        val builder=if(Build.VERSION.SDK_INT>=26)Notification.Builder(this,CHANNEL) else Notification.Builder(this).setPriority(Notification.PRIORITY_HIGH)
        val n=builder.setSmallIcon(R.drawable.ic_clock).setContentTitle("Alarm").setContentText("Dismiss or stop the alarm").setOngoing(true).setCategory(Notification.CATEGORY_ALARM).setContentIntent(open).apply{if(popup)setFullScreenIntent(open,true)}.addAction(Notification.Action.Builder(Icon.createWithResource(this,R.drawable.ic_clock),"Dismiss",stop).build()).addAction(Notification.Action.Builder(Icon.createWithResource(this,R.drawable.ic_clock),"Stop",stopDay).build()).build()
        if(Build.VERSION.SDK_INT>=29)startForeground(612,n,ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK) else startForeground(612,n)
        lock?.let{if(it.isHeld)it.release()}
        lock=getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"swiftclock:alarm").apply{acquire(15*60000L)}
        ringing=true
        if(popup)try{startActivity(ringScreen)}catch(e:Exception){Diagnostics.error(this,"Alarm screen launch",e)}
        startedAt=System.currentTimeMillis()
        BatteryLog.sample(this,"Alarm ring start","id=$alarmId")
        adjustVolume();captureVolumeKeys()
        ring();return START_NOT_STICKY
    }
    private fun adjustVolume(){
        val boost=AlarmPrefs.boost(this);val capture=AlarmPrefs.volumeStop(this)
        if(!boost&&!capture)return
        try{
            val audio=getSystemService(AudioManager::class.java)
            val max=audio.getStreamMaxVolume(AudioManager.STREAM_ALARM)
            val now=audio.getStreamVolume(AudioManager.STREAM_ALARM)
            val ceiling=if(capture&&max>1)max-1 else max
            val target=if(boost)ceiling else now.coerceIn(if(max>1)1 else 0,ceiling)
            if(target!=now){
                if(savedVolume<0)savedVolume=now
                ignoreUntil=System.currentTimeMillis()+1500L
                audio.setStreamVolume(AudioManager.STREAM_ALARM,target,0)
            }
        }catch(e:Exception){Diagnostics.error(this,"Alarm volume setup",e)}
    }
    private fun restoreVolume(){
        if(savedVolume<0)return
        try{ignoreUntil=System.currentTimeMillis()+1500L;getSystemService(AudioManager::class.java).setStreamVolume(AudioManager.STREAM_ALARM,savedVolume,0)}catch(e:Exception){Diagnostics.error(this,"Alarm volume restore",e)}
        savedVolume=-1
    }
    @Suppress("DEPRECATION")
    private fun captureVolumeKeys(){
        if(!AlarmPrefs.volumeStop(this))return
        if(!volumeRegistered){
            try{
                val filter=IntentFilter("android.media.VOLUME_CHANGED_ACTION")
                if(Build.VERSION.SDK_INT>=33)registerReceiver(volumeReceiver,filter,Context.RECEIVER_EXPORTED) else registerReceiver(volumeReceiver,filter)
                volumeRegistered=true
            }catch(e:Exception){Diagnostics.error(this,"Volume change receiver",e)}
        }
        if(session!=null)return
        try{
            val s=MediaSession(this,"SwiftClockAlarm")
            s.setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS or MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS)
            s.setPlaybackState(PlaybackState.Builder().setActions(0L).setState(PlaybackState.STATE_PLAYING,0L,1f).build())
            s.setPlaybackToRemote(object:VolumeProvider(VolumeProvider.VOLUME_CONTROL_RELATIVE,100,50){override fun onAdjustVolume(direction:Int){if(direction!=0)handler.post{volumeKey()}}})
            s.isActive=true
            session=s
        }catch(e:Exception){Diagnostics.error(this,"Volume button capture",e)}
    }
    private fun releaseKeys(){
        session?.let{try{it.isActive=false;it.release()}catch(_:Exception){}};session=null
        if(volumeRegistered){try{unregisterReceiver(volumeReceiver)}catch(_:Exception){};volumeRegistered=false}
    }
    private fun volumeKey(){
        if(!ringing)return
        if(AlarmPrefs.volumeAction(this)=="stop")snoozeLeft=0
        finish()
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
        if(startedAt>0L){BatteryLog.sample(this,"Alarm ring end","id=$alarmId ${(System.currentTimeMillis()-startedAt)/1000}s");startedAt=0L}
        restoreVolume();releaseKeys()
        ringing=false;try{sendBroadcast(Intent(ENDED).setPackage(packageName))}catch(_:Exception){}
        lock?.let{if(it.isHeld)it.release()};lock=null
        stopForeground(STOP_FOREGROUND_REMOVE);stopSelf()
    }
    override fun onDestroy(){ringing=false;player?.release();player=null;restoreVolume();releaseKeys();lock?.let{if(it.isHeld)it.release()};super.onDestroy()}
}
