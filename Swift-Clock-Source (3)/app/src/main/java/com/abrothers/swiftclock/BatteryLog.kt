package com.abrothers.swiftclock
import android.app.ActivityManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
internal object BatteryLog {
    private class Sample(val time: Long, val level: Int, val plugged: Boolean, val temp: Int, val current: Int?, val charge: Int?, val cpu: Long, val up: Long, val event: String, val detail: String)
    private fun file(c: Context) = File(c.createDeviceProtectedStorageContext().filesDir,"battery_log.txt")
    private val stamp = DateTimeFormatter.ofPattern("dd MMM yyyy HH:mm:ss",Locale.US)
    private val hourStamp = DateTimeFormatter.ofPattern("dd MMM HH:00",Locale.US)
    fun exists(c: Context) = file(c).length() > 0
    @Synchronized fun clear(c: Context) { file(c).delete() }
    @Synchronized fun sample(c: Context, event: String, detail: String = "") {
        try {
            if (!Diagnostics.enabled(c)) return
            val battery = c.registerReceiver(null,IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val level = battery?.let { val l = it.getIntExtra(BatteryManager.EXTRA_LEVEL,-1); val s = it.getIntExtra(BatteryManager.EXTRA_SCALE,100); if (l < 0 || s <= 0) -1 else l * 100 / s } ?: -1
            val plugged = (battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED,0) ?: 0) != 0
            val temp = battery?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE,0) ?: 0
            val manager = c.getSystemService(BatteryManager::class.java)
            val current = runCatching { manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW) }.getOrNull()?.takeIf { it != Int.MIN_VALUE && it != 0 }?.div(1000)
            val charge = runCatching { manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER) }.getOrNull()?.takeIf { it != Int.MIN_VALUE && it > 0 }?.div(1000)
            val up = SystemClock.elapsedRealtime() - Process.getStartElapsedRealtime()
            val line = listOf(System.currentTimeMillis(),level,if (plugged) 1 else 0,temp,current ?: "?",charge ?: "?",Process.getElapsedCpuTime(),up,event.replace('\t',' '),detail.replace('\t',' ').replace('\n',' ')).joinToString("\t")
            val f = file(c)
            if (f.length() > 120000L) f.writeText(f.readText().takeLast(80000).substringAfter('\n'))
            f.appendText(line + "\n")
        } catch (_: Exception) { }
    }
    private fun read(c: Context): List<Sample> {
        val f = file(c)
        if (!f.exists()) return emptyList()
        return f.readLines().mapNotNull { row ->
            val p = row.split('\t')
            if (p.size < 10) null else try { Sample(p[0].toLong(),p[1].toInt(),p[2] == "1",p[3].toInt(),p[4].toIntOrNull(),p[5].toIntOrNull(),p[6].toLong(),p[7].toLong(),p[8],p[9]) } catch (_: Exception) { null }
        }
    }
    private fun cpuDelta(previous: Sample?, now: Sample): Long = if (previous == null) 0L else if (now.cpu >= previous.cpu && now.up >= previous.up) now.cpu - previous.cpu else now.cpu
    private fun time(ms: Long) = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(stamp)
    private fun bucket(value: Int) = when (value) { 10 -> "Active"; 20 -> "Working set"; 30 -> "Frequent"; 40 -> "Rare"; 45 -> "Restricted"; 50 -> "Never"; else -> "Unknown ($value)" }
    private fun exitReason(value: Int) = when (value) { 1 -> "Exited itself"; 2 -> "Killed by signal"; 3 -> "Low memory"; 4 -> "Crash"; 5 -> "Native crash"; 6 -> "Not responding"; 7 -> "Start failure"; 8 -> "Permission change"; 9 -> "Excessive resource use"; 10 -> "Closed by user"; 11 -> "Stopped by user"; 12 -> "Dependency died"; 14 -> "Frozen"; else -> "Other ($value)" }
    @Synchronized fun report(c: Context): String {
        val out = StringBuilder("Battery and background activity\n")
        try {
            val power = c.getSystemService(PowerManager::class.java)
            val battery = c.registerReceiver(null,IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val level = battery?.let { val l = it.getIntExtra(BatteryManager.EXTRA_LEVEL,-1); val s = it.getIntExtra(BatteryManager.EXTRA_SCALE,100); if (l < 0 || s <= 0) -1 else l * 100 / s } ?: -1
            val plugged = (battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED,0) ?: 0) != 0
            out.append("Battery now: ").append(if (level >= 0) "$level%" else "unknown").append(if (plugged) " (charging)" else " (not charging)").append('\n')
            out.append("Power saver: ").append(power?.isPowerSaveMode).append('\n')
            out.append("Device idle (Doze): ").append(if (Build.VERSION.SDK_INT >= 23) power?.isDeviceIdleMode.toString() else "n/a").append('\n')
            out.append("Battery optimization ignored: ").append(if (Build.VERSION.SDK_INT >= 23) power?.isIgnoringBatteryOptimizations(c.packageName).toString() else "n/a").append('\n')
            if (Build.VERSION.SDK_INT >= 28) {
                out.append("Background restricted by user: ").append(c.getSystemService(ActivityManager::class.java)?.isBackgroundRestricted).append('\n')
                out.append("Standby bucket: ").append(runCatching { bucket(c.getSystemService(UsageStatsManager::class.java).appStandbyBucket) }.getOrDefault("unknown")).append('\n')
            }
            out.append("Process running for ").append((SystemClock.elapsedRealtime() - Process.getStartElapsedRealtime()) / 1000).append(" s, CPU used ").append(Process.getElapsedCpuTime()).append(" ms\n")
            if (Build.VERSION.SDK_INT >= 30) {
                val exits = runCatching { c.getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(c.packageName,0,5) }.getOrNull().orEmpty()
                if (exits.isNotEmpty()) {
                    out.append("Last process exits:\n")
                    exits.forEach { out.append("  ").append(time(it.timestamp)).append(" | ").append(exitReason(it.reason)).append(if (it.description.isNullOrBlank()) "" else " | " + it.description).append('\n') }
                }
            }
        } catch (e: Exception) { out.append("Some phone details are unavailable\n") }
        val samples = read(c)
        out.append("\nAndroid does not tell an app its own battery percentage. Compare the phone battery change with the app CPU time and wake ups in the same hour. For the exact figure open the phone Battery usage screen.\n")
        if (samples.isEmpty()) { out.append("\nNo battery records yet. Turn on Check Error Log and keep using the app.\n"); return out.toString() }
        val first = samples.first(); val last = samples.last()
        val hours = (last.time - first.time) / 3600000.0
        var cpuTotal = 0L; var previous: Sample? = null
        samples.forEach { cpuTotal += cpuDelta(previous,it); previous = it }
        out.append("\nRecorded from ").append(time(first.time)).append(" to ").append(time(last.time)).append('\n')
        if (first.level >= 0 && last.level >= 0 && hours >= 0.25 && !samples.any { it.plugged }) out.append("Battery change: ").append(first.level).append("% to ").append(last.level).append("% (").append(String.format(Locale.US,"%.1f",(first.level - last.level) / hours)).append("% per hour while not charging)\n")
        out.append("App CPU time recorded: ").append(cpuTotal).append(" ms, wake ups: ").append(samples.count { it.event != "App opened" && it.event != "Logging started" }).append('\n')
        out.append("\nHourly summary\n")
        samples.groupBy { it.time / 3600000L }.entries.sortedBy { it.key }.takeLast(24).forEach { (hour, rows) ->
            var cpu = 0L; var before: Sample? = samples.getOrNull(samples.indexOf(rows.first()) - 1)
            rows.forEach { cpu += cpuDelta(before,it); before = it }
            val start = rows.first(); val end = rows.last()
            val used = if (start.charge != null && end.charge != null && start.charge > end.charge) " | ${start.charge - end.charge} mAh drawn" else ""
            out.append(Instant.ofEpochMilli(hour * 3600000L).atZone(ZoneId.systemDefault()).format(hourStamp)).append(" | battery ").append(start.level).append("% to ").append(end.level).append("%").append(used)
                .append(" | records ").append(rows.size).append(" | app CPU ").append(cpu).append(" ms").append(if (rows.any { it.plugged }) " | charging" else "").append('\n')
        }
        out.append("\nRecent records\n")
        val tail = samples.takeLast(40)
        tail.forEachIndexed { i, s ->
            val before = if (i == 0) samples.getOrNull(samples.size - tail.size - 1) else tail[i - 1]
            out.append(time(s.time)).append(" | ").append(s.level).append("% ").append(if (s.plugged) "charging" else "not charging").append(" | ")
                .append(s.current?.let { "$it mA" } ?: "current n/a").append(" | ").append(String.format(Locale.US,"%.1f C",s.temp / 10.0)).append(" | CPU +").append(cpuDelta(before,s)).append(" ms | ")
                .append(s.event).append(if (s.detail.isBlank()) "" else " " + s.detail).append('\n')
        }
        return out.toString()
    }
}
