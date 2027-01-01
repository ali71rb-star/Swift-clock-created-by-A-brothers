package com.abrothers.swiftclock
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import java.time.Instant
import java.time.ZoneId
internal class Config(context: Context) {
    private val prefs = try {
        context.createDeviceProtectedStorageContext().getSharedPreferences("talking_clock", Context.MODE_PRIVATE)
    } catch (e: RuntimeException) {
        Log.w("TalkingClock", "Device-protected preferences unavailable", e)
        context.applicationContext.getSharedPreferences("talking_clock", Context.MODE_PRIVATE)
    }
    private fun boolean(key: String, default: Boolean) = try { prefs.getBoolean(key, default) } catch (_: ClassCastException) { default }
    private fun integer(key: String, default: Int) = try { prefs.getInt(key, default) } catch (_: ClassCastException) { default }
    private fun string(key: String, default: String) = try { prefs.getString(key, default) } catch (_: ClassCastException) { default }
    var enabled: Boolean
        get() = boolean("enabled", false)
        set(value) { prefs.edit().putBoolean("enabled",value).apply() }
    var format24: Boolean
        get() = boolean("format24", false)
        set(value) { prefs.edit().putBoolean("format24",value).apply() }
    var voice: String
        get() = string("voice","ahmad")?.takeIf{it in ClockCore.voices} ?: "ahmad"
        set(value) { prefs.edit().putString("voice",value).apply() }
    var interval: Int
        get() = integer("interval",60).coerceIn(1,1439)
        set(value) { prefs.edit().putInt("interval",value).apply() }
    var chime: Boolean
        get() = boolean("chime",false)
        set(value) { prefs.edit().putBoolean("chime",value).apply() }
    var bell: Int
        get() = integer("bell",0).coerceIn(0,ClockCore.bells.lastIndex)
        set(value) { prefs.edit().putInt("bell",value).apply() }
    var muted: Int
        get() = integer("muted_hours",0) and 0xffffff
        set(value) { prefs.edit().putInt("muted_hours",value and 0xffffff).apply() }
    fun isMuted(hour:Int)=muted and (1 shl hour) != 0
    fun bellKey(): String? = if (chime) ClockCore.bells[bell].second else null
    fun next(now: Instant = Instant.now()) = ClockCore.nextUnmuted(now,ZoneId.systemDefault(),interval,muted)
}
internal object Scheduler {
    const val FIRE = "com.abrothers.swiftclock.ANNOUNCE"
    private val slots=32..35
    const val WHEN = "scheduled_at"
    fun canExact(c: Context): Boolean {
        if (Build.VERSION.SDK_INT < 31) return true
        return try { c.getSystemService(AlarmManager::class.java)?.canScheduleExactAlarms() == true }
        catch (e: RuntimeException) { Diagnostics.error(c,"Exact alarm access check failed",e); false }
    }
    private fun alarmIntent(c: Context) = Intent(c, AnnouncementReceiver::class.java).setAction(FIRE)
    fun recover(c:Context)=refresh(c,reset=false)
    @Synchronized fun refresh(c: Context, now: Instant = Instant.now(), reset:Boolean=true) {
        val manager = c.getSystemService(AlarmManager::class.java) ?: return
        val config = Config(c)
        val storage=c.createDeviceProtectedStorageContext().getSharedPreferences("clock_queue",0)
        fun request(time:Long,backup:Boolean=false)=alarmIntent(c).setData(android.net.Uri.parse(if(backup)"clock://backup/$time" else "clock://slot/$time")).putExtra(WHEN,time).putExtra("backup",backup)
        fun cancel(id:Int,time:Long) { for(backup in listOf(false,true))PendingIntent.getBroadcast(c,if(backup)id+100 else id,request(time,backup),PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE)?.let { manager.cancel(it);it.cancel() } }
        if(!storage.getBoolean("migrated",false)) {
            PendingIntent.getBroadcast(c,32,alarmIntent(c),PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE)?.let { manager.cancel(it);it.cancel() }
            storage.edit().putBoolean("migrated",true).apply()
        }
        var fire=if(config.enabled && canExact(c)) config.next(now)?.toInstant() else null
        val desired=mutableListOf<Long>()
        repeat(slots.count()){val f=fire?:return@repeat;desired.add(f.toEpochMilli());fire=config.next(f)?.toInstant()}
        val assigned=mutableMapOf<Int,Long>()
        for(id in slots){
            val old=storage.getLong("slot$id",0L)
            if(!reset && old in desired){assigned[id]=old;continue}
            if(old!=0L)cancel(id,old)
        }
        for(t in desired){if(t !in assigned.values)assigned[slots.first { it !in assigned }]=t}
        val edit=storage.edit()
        for(id in slots){
            val time=assigned[id]
            if(time==null){edit.remove("slot$id");continue}
            try {
                val token=PendingIntent.getBroadcast(c,id,request(time),PendingIntent.FLAG_IMMUTABLE)
                ExactDelivery.arm(c,manager,time,token)
                edit.putLong("slot$id",time)
                val backup=PendingIntent.getBroadcast(c,id+100,request(time,true),PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE)
                if(time==desired.firstOrNull()){
                    val b=backup?:PendingIntent.getBroadcast(c,id+100,request(time,true),PendingIntent.FLAG_IMMUTABLE)
                    manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,time+3000,b)
                }else if(backup!=null){manager.cancel(backup);backup.cancel()}
            } catch(e:Exception){ Diagnostics.error(c,"Clock alarm scheduling",e) }
        }
        edit.apply()
    }
}
class MaintenanceReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        BatteryLog.sample(context,"Phone event",intent.action?.substringAfterLast('.')?:"")
        try { Scheduler.refresh(context);Recovery.ensure(context) }
        catch(e:Exception){Diagnostics.error(context,"Background restart",e)}
        try { AlarmStore.scheduleAll(context) }
        catch(e:Exception){Diagnostics.error(context,"Alarm restart",e)}
        BatteryTalk.sync(context)
    }
}
class AnnouncementReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Scheduler.FIRE) return
        val now = Instant.now()
        val target = intent.getLongExtra(Scheduler.WHEN,0L)
        val backup=intent.getBooleanExtra("backup",false)
        val config = Config(context)
        val late=now.toEpochMilli()-target
        if (!config.enabled || !Scheduler.canExact(context) || late !in 0L..240_000L) {
            Scheduler.refresh(context, now,reset=false)
            if(config.enabled && target>0 && late>240000 && !backup && context.createDeviceProtectedStorageContext().getSharedPreferences("clock_delivery",0).getLong("last",0L)!=target) Diagnostics.error(context,"Clock alarm delivered ${late/1000}s late; skipped")
            return
        }
        val store=context.createDeviceProtectedStorageContext().getSharedPreferences("clock_delivery",0)
        if(store.getLong("last",0L)>=target)return
        Scheduler.refresh(context, now,reset=false)
        val at = Instant.ofEpochMilli(target).atZone(ZoneId.systemDefault())
        if (!ClockCore.slot(at.hour,at.minute,config.interval) || at.second != 0 || config.isMuted(at.hour)) return
        store.edit().putLong("last",target).commit()
        val pending = goAsync()
        val lock = context.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"TalkingClock:Announcement")
        lock.setReferenceCounted(false)
        lock.acquire(14_000L)
        val clips = ClockCore.clips(now.atZone(ZoneId.systemDefault()).hour,now.atZone(ZoneId.systemDefault()).minute,config.format24,config.voice,config.bellKey())
        BatteryLog.sample(context,"Announcement start","clips=${clips.size}")
        Playback.play(context, clips) {
            BatteryLog.sample(context,"Announcement end")
            if (lock.isHeld) lock.release()
            pending.finish()
        }
    }
}
internal object Playback {
    private val handler = Handler(Looper.getMainLooper())
    private var active: Session? = null
    fun stop() { active?.finish() }
    fun play(context: Context, clips: List<String>, finished: (() -> Unit)? = null) {
        stop()
        val session = Session(context.applicationContext,clips,finished)
        active = session
        session.start()
    }
    private class Session(val context: Context, val clips: List<String>, val finished: (() -> Unit)?) {
        private var index = 0
        private var player: MediaPlayer? = null
        private var queued: MediaPlayer? = null
        private var ready = false
        private var done = false
        private val timeout = Runnable { Diagnostics.error(context,"Clock audio timeout");finish() }
        fun start() { handler.postDelayed(timeout,maxOf(12000L,clips.size*3000L)); prepareNext() }
        private fun prepareNext() {
            if(done || queued!=null)return
            if(index>=clips.size){if(player==null)finish();return}
            val clip=clips[index++];ready=false
            try {
                val mp=MediaPlayer();queued=mp
                mp.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                BundledAudio.attach(context,mp,clip)
                mp.setOnPreparedListener { if(!done && queued===it){ready=true;if(player==null) startQueued()} }
                mp.setOnCompletionListener { if(player===it){it.release();player=null;if(ready) startQueued() else if(queued==null) prepareNext()} }
                mp.setOnErrorListener { item,what,extra->
                    Diagnostics.error(context,"Clock audio failed: $clip ($what/$extra)")
                    if(player===item){item.release();player=null;if(ready)startQueued() else if(queued==null)prepareNext()}
                    else if(queued===item){item.release();queued=null;ready=false;prepareNext()};true
                }
                mp.prepareAsync()
            } catch(e:Exception){Diagnostics.error(context,"Clock audio setup: $clip",e);queued?.release();queued=null;ready=false;prepareNext()}
        }
        private fun startQueued(){
            val mp=queued?:return;queued=null;ready=false;player=mp
            try { mp.start();prepareNext() } catch(e:Exception){ Diagnostics.error(context,"Clock audio start",e);finish() }
        }
        fun finish() {
            if (done) return
            done = true
            handler.removeCallbacks(timeout)
            player?.release(); player = null
            queued?.release();queued=null
            if (active === this) active = null
            finished?.invoke()
        }
    }
}
