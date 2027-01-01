@file:Suppress("DEPRECATION")
package com.abrothers.swiftclock
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
class BatteryActivity : ScreenActivity() {
    private val rows = mutableListOf<TextView>()
    private lateinit var statusCard: LinearLayout
    private val changed = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) { refresh() }
    }
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        setup("Talking Battery",false)
        statusCard = card("BATTERY STATUS")
        statusCard.addView(button("Speak battery status") { Speaker.say(this,BatteryTalk.lines(BatteryTalk.read(this)).joinToString(". ")) })
        refresh()
        val options = card("ANNOUNCEMENTS")
        val group = stack().apply { visibility = if (BatteryTalk.enabled(this@BatteryActivity)) View.VISIBLE else View.GONE }
        options.addView(check("Use Talking Battery",BatteryTalk.enabled(this)) { on ->
            BatteryTalk.set(this,"enabled",on)
            group.visibility = if (on) View.VISIBLE else View.GONE
            BatteryTalk.sync(this)
            BatteryLog.sample(this,"Battery announcement setting","enabled=$on")
        })
        options.addView(label("When this is off the background service and its notification are stopped.",13,muted))
        group.addView(check("Announce when charging starts and stops",BatteryTalk.flag(this,"charge",true)) { BatteryTalk.set(this,"charge",it) })
        group.addView(check("Announce USB connected",BatteryTalk.flag(this,"usb_in",true)) { BatteryTalk.set(this,"usb_in",it) })
        group.addView(check("Announce USB disconnected",BatteryTalk.flag(this,"usb_out",true)) { BatteryTalk.set(this,"usb_out",it) })
        val intervals = listOf(0,5,10,20)
        group.addView(label("Announce battery level every",14,muted))
        group.addView(selector(listOf("Off","5 percent","10 percent","20 percent"),intervals.indexOf(BatteryTalk.number(this,"interval",0)).coerceAtLeast(0),"Announce battery level every") { BatteryTalk.set(this,"interval",intervals[it]) })
        val fullGroup = stack().apply { visibility = if (BatteryTalk.flag(this@BatteryActivity,"full",false)) View.VISIBLE else View.GONE }
        group.addView(check("Announce battery full",BatteryTalk.flag(this,"full",false)) { on -> BatteryTalk.set(this,"full",on); fullGroup.visibility = if (on) View.VISIBLE else View.GONE })
        fullGroup.addView(label("Times to announce battery full",14,muted))
        fullGroup.addView(selector((1..5).map { if (it == 1) "1 time" else "$it times" },BatteryTalk.number(this,"full_times",1).coerceIn(1,5) - 1,"Times to announce battery full") { BatteryTalk.set(this,"full_times",it + 1) })
        group.addView(fullGroup)
        val lowGroup = stack().apply { visibility = if (BatteryTalk.flag(this@BatteryActivity,"low",false)) View.VISIBLE else View.GONE }
        val lowInfo = label("",13,muted)
        fun lowText() { lowInfo.text = "Announces at " + BatteryRules.lowLevels(BatteryTalk.number(this,"low_times",3)).joinToString(", ") + " percent" }
        group.addView(check("Announce battery low",BatteryTalk.flag(this,"low",false)) { on -> BatteryTalk.set(this,"low",on); lowGroup.visibility = if (on) View.VISIBLE else View.GONE })
        lowGroup.addView(label("Times to announce battery low",14,muted))
        lowGroup.addView(selector((1..4).map { if (it == 1) "1 time" else "$it times" },BatteryTalk.number(this,"low_times",3).coerceIn(1,4) - 1,"Times to announce battery low") { BatteryTalk.set(this,"low_times",it + 1); lowText() })
        lowGroup.addView(lowInfo)
        lowText()
        group.addView(lowGroup)
        group.addView(button("Test announcements") { test() })
        options.addView(group)
    }
    private fun refresh() {
        val lines = BatteryTalk.lines(BatteryTalk.read(this))
        while (rows.size < lines.size) {
            val row = label("",16,ink).apply { setPadding(0,dp(4),0,dp(4)); isFocusable = true }
            rows += row
            statusCard.addView(row,statusCard.childCount - 1)
        }
        while (rows.size > lines.size) statusCard.removeView(rows.removeAt(rows.size - 1))
        lines.forEachIndexed { i,line -> if (rows[i].text.toString() != line) rows[i].text = line }
    }
    private fun test() {
        val cfg = BatteryTalk.config(this)
        val level = (BatteryTalk.read(this).level / 5 * 5).coerceIn(5,100)
        val clips = mutableListOf<String>()
        if (cfg.charge) clips += listOf("battery/charger_in_sound.ogg","battery/start.ogg","battery/charger_out_sound.ogg","battery/stop.ogg")
        if (cfg.usbIn) clips += listOf("battery/usb_in_sound.ogg","battery/usb_in.ogg")
        if (cfg.usbOut) clips += listOf("battery/usb_out_sound.ogg","battery/usb_out.ogg")
        if (cfg.interval > 0) clips += "battery/$level.ogg"
        if (cfg.low) BatteryRules.lowLevels(cfg.lowTimes).forEach { clips += if (it <= 5) "battery/critical.ogg" else "battery/low_sound.ogg"; clips += "battery/low.ogg"; clips += "battery/$it.ogg" }
        if (cfg.full) { clips += "battery/full_sound.ogg"; repeat(cfg.fullTimes) { clips += "battery/full.ogg" } }
        if (clips.isEmpty()) { Toast.makeText(this,"Turn on an announcement option to test it",Toast.LENGTH_SHORT).show(); return }
        BatteryLog.sample(this,"Battery announcement test",clips.size.toString())
        Playback.play(this,clips)
    }
    private val handler = Handler(Looper.getMainLooper())
    private val ticker = object : Runnable {
        override fun run() { refresh(); handler.postDelayed(this,2000L) }
    }
    override fun onResume() {
        super.onResume()
        registerReceiver(changed,IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        ticker.run()
    }
    override fun onPause() {
        handler.removeCallbacks(ticker)
        try { unregisterReceiver(changed) } catch (_: Exception) { }
        super.onPause()
    }
}
