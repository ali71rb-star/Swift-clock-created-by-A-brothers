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
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.IBinder
import java.io.File
import kotlin.math.abs
internal class BatteryConfig(val charge: Boolean, val usbIn: Boolean, val usbOut: Boolean, val interval: Int, val full: Boolean, val fullTimes: Int, val low: Boolean, val lowTimes: Int)
internal class BatteryState(var level: Int = -1, var plugged: Boolean? = null, var fullDone: Boolean = false, var usb: Boolean = false)
internal class BatteryReading(val level: Int, val tempC: Float, val plugged: Boolean, val source: String, val status: Int, val currentMa: Int?, val voltageV: Float, val chargerV: Float?, val chargerMa: Int?, val health: String, val healthPercent: Int?, val cycles: Int?)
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
    fun next(s: BatteryState, level: Int, plugged: Boolean, usb: Boolean, cfg: BatteryConfig): List<String> {
        val out = mutableListOf<String>()
        val before = s.level
        val wasPlugged = s.plugged
        val wasUsb = s.usb
        s.level = level; s.plugged = plugged
        if (plugged) s.usb = usb
        if (wasPlugged == null) { s.fullDone = plugged && level >= 100; return out }
        if (wasPlugged != plugged) {
            if (plugged) {
                if (usb) { if (cfg.usbIn) out += listOf("battery/usb_in_sound.ogg","battery/usb_in.ogg") }
                else if (cfg.charge) out += listOf("battery/charger_in_sound.ogg","battery/start.ogg")
            } else {
                if (wasUsb) { if (cfg.usbOut) out += listOf("battery/usb_out_sound.ogg","battery/usb_out.ogg") }
                else if (cfg.charge) out += listOf("battery/charger_out_sound.ogg","battery/stop.ogg")
            }
            if (!plugged) s.fullDone = false
        }
        if (level < 100) s.fullDone = false
        if (before >= 0 && level != before) {
            val lowHit = if (cfg.low && !plugged && level < before) lowLevels(cfg.lowTimes).filter { level <= it && it < before }.minOrNull() else null
            if (lowHit != null) { out += if (lowHit <= 5) "battery/critical.ogg" else "battery/low_sound.ogg"; out += "battery/low.ogg"; out += clip(lowHit) }
            else if (cfg.interval > 0) {
                val step = cfg.interval
                val hit = if (level > before) level / step * step else (level + step - 1) / step * step
                val crossed = if (level > before) hit > before else hit < before
                if (crossed && hit in 5..100) out += clip(hit)
            }
        }
        if (cfg.full && plugged && level >= 100 && !s.fullDone) { s.fullDone = true; out += "battery/full_sound.ogg"; repeat(cfg.fullTimes.coerceIn(1,5)) { out += "battery/full.ogg" } }
        return out
    }
}
internal object BatteryTalk {
    const val CYCLE_LIFE = 500
    private fun prefs(c: Context) = c.createDeviceProtectedStorageContext().getSharedPreferences("battery_talk",0)
    fun enabled(c: Context) = prefs(c).getBoolean("enabled",false)
    fun config(c: Context): BatteryConfig {
        val p = prefs(c)
        return BatteryConfig(p.getBoolean("charge",true),p.getBoolean("usb_in",true),p.getBoolean("usb_out",true),p.getInt("interval",0),p.getBoolean("full",false),p.getInt("full_times",1),p.getBoolean("low",false),p.getInt("low_times",3))
    }
    fun set(c: Context, key: String, value: Boolean) { prefs(c).edit().putBoolean(key,value).apply() }
    fun set(c: Context, key: String, value: Int) { prefs(c).edit().putInt(key,value).apply() }
    fun save(c: Context, s: BatteryState) {
        prefs(c).edit().putInt("st_level",s.level).putInt("st_plugged",when (s.plugged) { null -> -1; true -> 1; else -> 0 }).putBoolean("st_full",s.fullDone).putBoolean("st_usb",s.usb).putLong("st_time",System.currentTimeMillis()).apply()
    }
    fun restore(c: Context, s: BatteryState) {
        val p = prefs(c)
        if (System.currentTimeMillis() - p.getLong("st_time",0L) > 30 * 60 * 1000L) return
        s.level = p.getInt("st_level",-1)
        s.plugged = when (p.getInt("st_plugged",-1)) { 1 -> true; 0 -> false; else -> null }
        s.fullDone = p.getBoolean("st_full",false)
        s.usb = p.getBoolean("st_usb",false)
    }
    fun flag(c: Context, key: String, default: Boolean) = prefs(c).getBoolean(key,default)
    fun number(c: Context, key: String, default: Int) = prefs(c).getInt(key,default)
    fun restartSoon(c: Context) {
        try {
            if (!enabled(c)) return
            val alarms = c.getSystemService(android.app.AlarmManager::class.java)
            val pending = PendingIntent.getBroadcast(c,616,Intent(c,MaintenanceReceiver::class.java).setAction("com.abrothers.swiftclock.RESTART_BATTERY"),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val at = System.currentTimeMillis() + 3000L
            if (Build.VERSION.SDK_INT >= 23) alarms.setExactAndAllowWhileIdle(android.app.AlarmManager.RTC_WAKEUP,at,pending) else alarms.setExact(android.app.AlarmManager.RTC_WAKEUP,at,pending)
        } catch (e: Exception) { Diagnostics.error(c,"Talking Battery restart",e) }
    }
    fun sync(c: Context) {
        try {
            val intent = Intent(c,BatteryService::class.java)
            if (enabled(c)) { if (BatteryService.running) return; if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(intent) else c.startService(intent) } else c.stopService(intent)
        } catch (e: Exception) { Diagnostics.error(c,"Talking Battery service",e) }
    }
    private val samples = ArrayDeque<Int>()
    private fun sysLong(f: File): Long? = try { f.readText().trim().toLongOrNull() } catch (_: Exception) { null }
    private fun supplies(): List<File> = try { File("/sys/class/power_supply").listFiles()?.sortedBy { it.name } ?: emptyList() } catch (_: Exception) { emptyList() }
    private fun milliamps(raw: Long, charging: Boolean, level: Int): Int? {
        val v = abs(raw)
        if (v == 0L || raw == Int.MIN_VALUE.toLong()) return null
        return when {
            v >= 100000L -> (v / 1000).toInt()
            v >= 10000L -> if (charging && level < 95) (v / 10).toInt() else (v / 1000).toInt()
            else -> v.toInt()
        }
    }
    private fun volts(raw: Long): Float? {
        val v = abs(raw)
        return when {
            v == 0L -> null
            v >= 100000L -> v / 1000000f
            v >= 1000L -> v / 1000f
            else -> v.toFloat()
        }
    }
    private fun averaged(value: Int?): Int? {
        if (value == null) { samples.clear(); return null }
        samples.addLast(value)
        while (samples.size > 5) samples.removeFirst()
        return samples.sum() / samples.size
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
        val all = supplies()
        val battery = all.firstOrNull { it.name.equals("battery",true) } ?: all.firstOrNull { File(it,"type").let { t -> try { t.readText().trim().equals("Battery",true) } catch (_: Exception) { false } } }
        val raw = runCatching { manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW) }.getOrNull()?.toLong()?.takeIf { it != Int.MIN_VALUE.toLong() && it != 0L }
            ?: battery?.let { sysLong(File(it,"current_now")) }
        val current = averaged(raw?.let { milliamps(it,plug != 0,level) })
        val online = all.filter { it !== battery && sysLong(File(it,"online")) == 1L }
        val chargerV = online.firstNotNullOfOrNull { s -> sysLong(File(s,"voltage_now"))?.let { volts(it) } }?.takeIf { it in 2f..30f }
        val chargerMa = online.firstNotNullOfOrNull { s -> (sysLong(File(s,"input_current_now")) ?: sysLong(File(s,"current_now")))?.let { milliamps(it,true,level) } }
        val rawVoltage = b?.getIntExtra(BatteryManager.EXTRA_VOLTAGE,0)?.toLong() ?: 0L
        val voltage = volts(rawVoltage) ?: battery?.let { sysLong(File(it,"voltage_now"))?.let { v -> volts(v) } } ?: 0f
        val health = when (b?.getIntExtra(BatteryManager.EXTRA_HEALTH,BatteryManager.BATTERY_HEALTH_UNKNOWN)) {
            BatteryManager.BATTERY_HEALTH_GOOD -> "Good"
            BatteryManager.BATTERY_HEALTH_OVERHEAT -> "Overheated"
            BatteryManager.BATTERY_HEALTH_DEAD -> "Dead"
            BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "Over voltage"
            BatteryManager.BATTERY_HEALTH_COLD -> "Cold"
            BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE -> "Failure"
            else -> "Unknown"
        }
        val capacity = if (Build.VERSION.SDK_INT >= 34) runCatching { manager.getIntProperty(10) }.getOrNull()?.takeIf { it in 1..100 } else null
        val cycles = if (Build.VERSION.SDK_INT >= 34) b?.getIntExtra("android.os.extra.CYCLE_COUNT",-1)?.takeIf { it > 0 } else null
        val tempRaw = b?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE,0) ?: 0
        return BatteryReading(level,tempRaw / 10f,plug != 0,source,b?.getIntExtra(BatteryManager.EXTRA_STATUS,0) ?: 0,current,voltage,chargerV,chargerMa,health,capacity,cycles)
    }
    fun sensors(c: Context): String {
        val sb = StringBuilder("Battery sensor values\n")
        val manager = c.getSystemService(BatteryManager::class.java)
        fun prop(name: String, id: Int) { sb.append(name).append(": ").append(runCatching { manager.getIntProperty(id) }.getOrNull()).append('\n') }
        prop("CURRENT_NOW",BatteryManager.BATTERY_PROPERTY_CURRENT_NOW); prop("CURRENT_AVERAGE",BatteryManager.BATTERY_PROPERTY_CURRENT_AVERAGE); prop("CHARGE_COUNTER",BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER); prop("CAPACITY",BatteryManager.BATTERY_PROPERTY_CAPACITY)
        val b = c.registerReceiver(null,IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        sb.append("EXTRA_VOLTAGE: ").append(b?.getIntExtra(BatteryManager.EXTRA_VOLTAGE,-1)).append("  EXTRA_TEMPERATURE: ").append(b?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE,-1)).append("  EXTRA_PLUGGED: ").append(b?.getIntExtra(BatteryManager.EXTRA_PLUGGED,-1)).append('\n')
        for (dir in supplies()) {
            sb.append(dir.name).append(':')
            for (name in listOf("type","online","status","current_now","input_current_now","constant_charge_current","voltage_now","charge_counter","capacity","health","cycle_count","charge_full","charge_full_design")) {
                val value = try { File(dir,name).takeIf { it.exists() }?.readText()?.trim() } catch (_: Exception) { null }
                if (value != null) sb.append(' ').append(name).append('=').append(value)
            }
            sb.append('\n')
        }
        return sb.toString()
    }
    fun lines(r: BatteryReading): List<String> {
        val out = mutableListOf<String>()
        out += "Battery ${r.level} percent"
        out += "Temperature ${"%.1f".format(r.tempC)} degrees Celsius"
        if (r.plugged) {
            out += "Charger connected: ${r.source}"
            out += if (r.currentMa != null) "Battery charging current ${r.currentMa} milliamps" else "Battery charging current unavailable"
            out += "Battery voltage ${"%.2f".format(r.voltageV)} volts"
            r.chargerV?.let { out += "Charger voltage ${"%.2f".format(it)} volts" }
            r.chargerMa?.let { out += "Charger input current $it milliamps" }
            if (r.currentMa != null && r.voltageV > 0f) out += "Charging power ${"%.1f".format(r.currentMa * r.voltageV / 1000f)} watts"
            out += if (r.status == BatteryManager.BATTERY_STATUS_FULL) "Charging speed: Battery full" else "Charging speed: ${BatteryRules.speed(r.currentMa)}"
        } else {
            out += "Not charging"
            out += "Battery voltage ${"%.2f".format(r.voltageV)} volts"
        }
        out += "Battery health: ${r.health}" + (r.healthPercent?.let { ", $it percent capacity" } ?: "")
        out += if (r.cycles != null) "Charge cycles: ${r.cycles} used, about ${(CYCLE_LIFE - r.cycles).coerceAtLeast(0)} remaining before the battery starts to wear out (typical life $CYCLE_LIFE cycles)" else "Charge cycles: this phone does not report them"
        return out
    }
}
class BatteryService : Service() {
    companion object { const val CHANNEL = "battery_watch"; @Volatile var running = false }
    private val state = BatteryState()
    private var registered = false
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) { handle(i) }
    }
    private val handler = Handler(Looper.getMainLooper())
    private var settle: Runnable? = null
    private var lock: PowerManager.WakeLock? = null
    override fun onBind(i: Intent?): IBinder? = null
    private fun hold(ms: Long) {
        try {
            val l = lock ?: getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"swiftclock:battery").also { it.setReferenceCounted(false); lock = it }
            l.acquire(ms)
        } catch (e: Exception) { Diagnostics.error(this,"Battery wake lock",e) }
    }
    private fun release() { try { lock?.takeIf { it.isHeld }?.release() } catch (_: Exception) { } }
    private fun handle(i: Intent) {
        hold(6000L)
        val plug = i.action == Intent.ACTION_POWER_CONNECTED || i.action == Intent.ACTION_POWER_DISCONNECTED
        val plugged = i.getIntExtra(BatteryManager.EXTRA_PLUGGED,0) != 0
        if (plug || (state.plugged != null && state.plugged != plugged)) {
            settle?.let { handler.removeCallbacks(it) }
            val task = Runnable { settle = null; registerReceiver(null,IntentFilter(Intent.ACTION_BATTERY_CHANGED))?.let { process(it) } }
            settle = task
            handler.postDelayed(task,500L)
            return
        }
        if (settle == null) process(i)
    }
    private fun process(i: Intent) {
        try {
            val raw = i.getIntExtra(BatteryManager.EXTRA_LEVEL,-1)
            val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE,100)
            if (raw < 0 || scale <= 0) return
            val plugType = i.getIntExtra(BatteryManager.EXTRA_PLUGGED,0)
            val clips = BatteryRules.next(state,raw * 100 / scale,plugType != 0,plugType and BatteryManager.BATTERY_PLUGGED_USB != 0,BatteryTalk.config(this))
            BatteryTalk.save(this,state)
            if (clips.isNotEmpty()) {
                hold(clips.size * 3500L + 3000L)
                Playback.play(this,clips) { release() }
                BatteryLog.sample(this,"Battery announcement",clips.joinToString(" ") { it.removePrefix("battery/").removeSuffix(".ogg") })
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
            val n = builder.setSmallIcon(R.drawable.ic_clock).setContentTitle("Talking Battery").setContentText("Watching the battery for announcements").setOngoing(false).setShowWhen(false).setVisibility(Notification.VISIBILITY_SECRET).setContentIntent(open).build()
            if (Build.VERSION.SDK_INT >= 34) startForeground(615,n,ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE) else startForeground(615,n)
            running = true
            if (!registered) {
                BatteryTalk.restore(this,state)
                val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
                filter.addAction(Intent.ACTION_POWER_CONNECTED)
                filter.addAction(Intent.ACTION_POWER_DISCONNECTED)
                val sticky = registerReceiver(receiver,filter)
                registered = true
                BatteryLog.sample(this,"Talking Battery started")
                sticky?.let { handle(it) }
            }
        } catch (e: Exception) { Diagnostics.error(this,"Talking Battery start",e); stopSelf() }
        return START_STICKY
    }
    override fun onTaskRemoved(rootIntent: Intent?) {
        BatteryTalk.restartSoon(this)
        super.onTaskRemoved(rootIntent)
    }
    override fun onDestroy() {
        running = false
        settle?.let { handler.removeCallbacks(it) }
        release()
        if (registered) { try { unregisterReceiver(receiver) } catch (_: Exception) { }; registered = false; BatteryLog.sample(this,"Talking Battery stopped") }
        super.onDestroy()
    }
}
