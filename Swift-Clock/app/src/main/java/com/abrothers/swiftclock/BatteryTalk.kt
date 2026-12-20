package com.abrothers.swiftclock
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.BatteryManager
import android.os.Build
import android.os.IBinder
import kotlin.math.abs
internal class BatteryConfig(val charge: Boolean, val interval: Int, val full: Boolean, val fullTimes: Int, val low: Boolean, val lowTimes: Int)
internal class BatteryState(var level: Int = -1, var plugged: Boolean? = null, var fullDone: Boolean = false)
internal class BatteryReading(val level: Int, val tempC: Float, val plugged: Boolean, val source: String, val status: Int, val currentMa: Int?, val voltageV: Float, val health: String, val healthPercent: Int?, val cycles: Int?)
internal object BatteryRules {
    fun lowLevels(times: Int): List<Int> = if (times <= 1) listOf(15) else listOf(20,15,10,5).takeLast(times.coerceAtMost(4))
    fun speed(ma: Int?): String = when {
        ma == null -> "Unavailable"
        ma < 200 -> "Extremely slow"
        ma < 400 -> "Very slow"
        ma < 500 -> "Slow"
        ma < 1200 -> "Normal"
        ma < 2000 -> "Fast"
        else -> "Excellent"
    }
    private fun clip(level: Int) = "battery/$level.ogg"
    fun next(s: BatteryState, level: Int, plugged: Boolean, cfg: BatteryConfig): List<String> {
        val out = mutableListOf<String>()
        val before = s.level
        val wasPlugged = s.plugged
        s.level = level; s.plugged = plugged
        if (wasPlugged == null) { s.fullDone = plugged && level >= 100; return out }
        if (wasPlugged != plugged) {
            if (cfg.charge) out += if (plugged) "battery/start.ogg" else "battery/stop.ogg"
            if (!plugged) s.fullDone = false
        }
        if (level < 100) s.fullDone = false
        if (before >= 0 && level != before) {
            val lowHit = if (cfg.low && !plugged && level < before) lowLevels(cfg.lowTimes).filter { level <= it && it < before }.minOrNull() else null
            if (lowHit != null) { out += "battery/low.ogg"; out += clip(lowHit) }
            else if (cfg.interval > 0) {
                val step = cfg.interval
                val hit = if (level > before) level / step * step else (level + step - 1) / step * step
                val crossed = if (level > before) hit > before else hit < before
                if (crossed && hit in 5..100) out += clip(hit)
            }
        }
        if (cfg.full && plugged && level >= 100 && !s.fullDone) { s.fullDone = true; repeat(cfg.fullTimes.coerceIn(1,5)) { out += "battery/full.ogg" } }
        return out
    }
}
internal object BatteryTalk {
    private fun prefs(c: Context) = c.createDeviceProtectedStorageContext().getSharedPreferences("battery_talk",0)
    fun enabled(c: Context) = prefs(c).getBoolean("enabled",false)
    fun config(c: Context): BatteryConfig {
        val p = prefs(c)
        return BatteryConfig(p.getBoolean("charge",true),p.getInt("interval",0),p.getBoolean("full",false),p.getInt("full_times",1),p.getBoolean("low",false),p.getInt("low_times",3))
    }
    fun set(c: Context, key: String, value: Boolean) { prefs(c).edit().putBoolean(key,value).apply() }
    fun set(c: Context, key: String, value: Int) { prefs(c).edit().putInt(key,value).apply() }
    fun flag(c: Context, key: String, default: Boolean) = prefs(c).getBoolean(key,default)
    fun number(c: Context, key: String, default: Int) = prefs(c).getInt(key,default)
    fun sync(c: Context) {
        try {
            val intent = Intent(c,BatteryService::class.java)
            if (enabled(c)) { if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(intent) else c.startService(intent) } else c.stopService(intent)
        } catch (e: Exception) { Diagnostics.error(c,"Talking Battery service",e) }
    }
    fun read(c: Context): BatteryReading {
        val b = c.registerReceiver(null,IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val rawLevel = b?.getIntExtra(BatteryManager.EXTRA_LEVEL,-1) ?: -1
        val scale = b?.getIntExtra(BatteryManager.EXTRA_SCALE,100) ?: 100
        val level = if (rawLevel < 0 || scale <= 0) -1 else rawLevel * 100 / scale
        val plug = b?.getIntExtra(BatteryManager.EXTRA_PLUGGED,0) ?: 0
        val source = when {
            plug and BatteryManager.BATTERY_PLUGGED_AC != 0 -> "AC charger"
            plug and BatteryManager.BATTERY_PLUGGED_USB != 0 -> "USB"
            plug and BatteryManager.BATTERY_PLUGGED_WIRELESS != 0 -> "Wireless charger"
            plug != 0 -> "Charger"
            else -> ""
        }
        val manager = c.getSystemService(BatteryManager::class.java)
        val raw = runCatching { manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW) }.getOrNull()
        val magnitude = if (raw == null || raw == Int.MIN_VALUE) 0 else abs(raw)
        val current = if (magnitude == 0) null else if (magnitude >= 10000) magnitude / 1000 else magnitude
        val health = when (b?.getIntExtra(BatteryManager.EXTRA_HEALTH,BatteryManager.BATTERY_HEALTH_UNKNOWN)) {
            BatteryManager.BATTERY_HEALTH_GOOD -> "Good"
            BatteryManager.BATTERY_HEALTH_OVERHEAT -> "Overheated"
            BatteryManager.BATTERY_HEALTH_DEAD -> "Dead"
            BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "Over voltage"
            BatteryManager.BATTERY_HEALTH_COLD -> "Cold"
            BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE -> "Failure"
            else -> "Unknown"
        }
        val capacity = if (Build.VERSION.SDK_INT >= 34) runCatching { manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_STATE_OF_HEALTH) }.getOrNull()?.takeIf { it in 1..100 } else null
        val cycles = if (Build.VERSION.SDK_INT >= 34) b?.getIntExtra(BatteryManager.EXTRA_CYCLE_COUNT,-1)?.takeIf { it > 0 } else null
        return BatteryReading(level,(b?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE,0) ?: 0) / 10f,plug != 0,source,b?.getIntExtra(BatteryManager.EXTRA_STATUS,0) ?: 0,current,(b?.getIntExtra(BatteryManager.EXTRA_VOLTAGE,0) ?: 0) / 1000f,health,capacity,cycles)
    }
    fun lines(r: BatteryReading): List<String> {
        val out = mutableListOf<String>()
        out += "Battery ${r.level} percent"
        out += "Temperature ${"%.1f".format(r.tempC)} degrees Celsius"
        if (r.plugged) {
            out += "Charger connected: ${r.source}"
            out += if (r.currentMa != null) "Charging current ${r.currentMa} milliamps" else "Charging current unavailable"
            out += "Battery voltage ${"%.2f".format(r.voltageV)} volts"
            out += if (r.status == BatteryManager.BATTERY_STATUS_FULL) "Charging speed: Battery full" else "Charging speed: ${BatteryRules.speed(r.currentMa)}"
        } else {
            out += "Not charging"
            out += "Battery voltage ${"%.2f".format(r.voltageV)} volts"
        }
        out += "Battery health: ${r.health}" + (r.healthPercent?.let { ", $it percent capacity" } ?: "") + (r.cycles?.let { ", $it charge cycles" } ?: "")
        return out
    }
}
class BatteryService : Service() {
    companion object { const val CHANNEL = "battery_watch" }
    private val state = BatteryState()
    private var registered = false
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) { handle(i) }
    }
    override fun onBind(i: Intent?): IBinder? = null
    private fun handle(i: Intent) {
        try {
            val raw = i.getIntExtra(BatteryManager.EXTRA_LEVEL,-1)
            val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE,100)
            if (raw < 0 || scale <= 0) return
            val clips = BatteryRules.next(state,raw * 100 / scale,i.getIntExtra(BatteryManager.EXTRA_PLUGGED,0) != 0,BatteryTalk.config(this))
            if (clips.isNotEmpty()) {
                BatteryLog.sample(this,"Battery announcement",clips.joinToString(" ") { it.removePrefix("battery/").removeSuffix(".ogg") })
                Playback.play(this,clips)
            }
        } catch (e: Exception) { Diagnostics.error(this,"Battery announcement",e) }
    }
    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        try {
            val nm = getSystemService(NotificationManager::class.java)
            if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel(CHANNEL,"Talking Battery",NotificationManager.IMPORTANCE_MIN))
            val open = PendingIntent.getActivity(this,615,Intent(this,BatteryActivity::class.java),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            @Suppress("DEPRECATION")
            val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this,CHANNEL) else Notification.Builder(this).setPriority(Notification.PRIORITY_MIN)
            val n = builder.setSmallIcon(R.drawable.ic_clock).setContentTitle("Talking Battery").setContentText("Watching the battery for announcements").setOngoing(true).setContentIntent(open).build()
            if (Build.VERSION.SDK_INT >= 34) startForeground(615,n,ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE) else startForeground(615,n)
            if (!registered) {
                val sticky = registerReceiver(receiver,IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                registered = true
                BatteryLog.sample(this,"Talking Battery started")
                sticky?.let { handle(it) }
            }
        } catch (e: Exception) { Diagnostics.error(this,"Talking Battery start",e); stopSelf() }
        return START_STICKY
    }
    override fun onDestroy() {
        if (registered) { try { unregisterReceiver(receiver) } catch (_: Exception) { }; registered = false; BatteryLog.sample(this,"Talking Battery stopped") }
        super.onDestroy()
    }
}
