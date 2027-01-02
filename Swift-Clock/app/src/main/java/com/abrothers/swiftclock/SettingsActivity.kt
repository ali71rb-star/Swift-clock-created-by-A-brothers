@file:Suppress("DEPRECATION")
package com.abrothers.swiftclock
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.*
class SettingsActivity : ScreenActivity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        setup("Settings",false)
        column.addView(check("Use alarm",AlarmPrefs.enabled(this)) { AlarmPrefs.setEnabled(this,it); AlarmStore.scheduleAll(this) })
        column.addView(button("Home screen") { homeScreen() })
        column.addView(button("Permission Manager") { permissionManager() })
        column.addView(button("About") { about() })
    }
    private fun supportInfo():String{
        val memory=android.app.ActivityManager.MemoryInfo();getSystemService(android.app.ActivityManager::class.java).getMemoryInfo(memory)
        val storage=android.os.StatFs(android.os.Environment.getDataDirectory().path).totalBytes
        fun gb(n:Long)=String.format(java.util.Locale.US,"%.1f GB",n/1e9)
        fun yes(v:Boolean)=if(v)"allowed" else "not allowed"
        val processor=if(Build.VERSION.SDK_INT>=31)Build.SOC_MANUFACTURER+" "+Build.SOC_MODEL else runCatching{java.io.File("/proc/cpuinfo").useLines{seq->seq.firstOrNull{it.startsWith("Hardware")||it.startsWith("model name")}?.substringAfter(':')?.trim()}}.getOrNull()?:Build.HARDWARE
        val battery=BatteryTalk.read(this)
        val power=getSystemService(android.os.PowerManager::class.java)
        val overlay=Build.VERSION.SDK_INT<23||android.provider.Settings.canDrawOverlays(this)
        val fullScreen=Build.VERSION.SDK_INT<34||getSystemService(android.app.NotificationManager::class.java).canUseFullScreenIntent()
        val version=packageManager.getPackageInfo(packageName,0).versionName
        return "Phone: ${Build.MANUFACTURER} ${Build.MODEL}\nBrand: ${Build.BRAND}\nProcessor: $processor (${Runtime.getRuntime().availableProcessors()} cores, ${Build.SUPPORTED_ABIS.joinToString("/")})\nRAM: ${gb(memory.totalMem)}\nInternal storage: ${gb(storage)}\nAndroid: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\n\nBattery: ${battery.level}% ${if(battery.plugged)"charging" else "not charging"}, ${"%.1f".format(battery.tempC)} C, health ${battery.health}\nPower saver: ${power.isPowerSaveMode}\nBattery optimization ignored: ${batteryAllowed()}\n\nApp $version permissions\nNotifications: ${yes(notificationsAllowed())}\nExact alarms: ${yes(!exactNeeded())}\nDisplay over other apps: ${yes(overlay)}\nFull screen alarm: ${yes(fullScreen)}\n\nApp settings\nAlarm popup: ${AlarmPrefs.popup(this)}\nVolume button stops alarm: ${AlarmPrefs.volumeStop(this)} (${AlarmPrefs.volumeAction(this)})\nAlarm volume boost: ${AlarmPrefs.boost(this)}\nSet alarm by text box: ${AlarmPrefs.textMode(this)}\nTalking Battery: ${BatteryTalk.enabled(this)}\nTalking clock interval: ${Config(this).interval} minutes, voice ${Config(this).voice}\n\nThis information is sent only to help fix issues."
    }
    private fun homeScreen() {
        val view = panel()
        view.addView(label("Choose what appears on the home screen. Long press a button on the home screen to move or remove it.",14,muted))
        for (item in HomeMenu.items.filter { it.id != "settings" }) view.addView(check(item.label,!HomeMenu.hidden(this,item.id)) { HomeMenu.setHidden(this,item.id,!it) })
        AlertDialog.Builder(this).setTitle("Home screen").setView(ScrollView(this).apply { addView(view) }).setPositiveButton("Close",null).show()
    }
    private fun about(){
        val view=panel()
        view.addView(label("Swift Clock Created by A Brothers 1.0",21,ink,true))
        view.addView(label("Swift Clock speaks the time in Urdu or English at the interval you choose, with optional chimes and mute hours. Its alarm manager keeps as many alarms as you like, each with its own On and Off switch, ringtone preview, custom ringtone files and repeat after dismissing. Built by the A Brothers team for blind and low vision users. Diagnostics stay on this phone unless you copy or share them.\n\nCredits: Created by the A Brothers team. Developed by Ali Gujjar. Tested by Ahmad Ali, Shoaib Akhtar and Noor Hassan. Idea by Azlan Tahir.",15,muted))
        fun whatsapp(message:String){val uri=Uri.parse("https://wa.me/923477583735").buildUpon().appendQueryParameter("text",message).build();launch(Intent(Intent.ACTION_VIEW,uri))}
        view.addView(button("Contact Us"){
            whatsapp(supportInfo())
        })
        val tools=stack()
        val entries=label("",13,ink).apply{setTextIsSelectable(true)}
        val log=ScrollView(this).apply{addView(entries)}
        fun update(on:Boolean){tools.visibility=if(on)View.VISIBLE else View.GONE;if(on)entries.text=Diagnostics.report(this)}
        tools.addView(log,LinearLayout.LayoutParams(-1,dp(280)))
        tools.addView(button("Copy") {
            getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText("Talking Clock diagnostics",Diagnostics.report(this)))
            Toast.makeText(this,"Diagnostics copied",Toast.LENGTH_SHORT).show()
        })
        tools.addView(button("Share") { if(!Diagnostics.hasErrors(this))Toast.makeText(this,"No errors recorded",Toast.LENGTH_SHORT).show() else {entries.text=Diagnostics.report(this);whatsapp(entries.text.toString())} })
        tools.addView(button("Clear") { Diagnostics.clear(this);update(true) })
        tools.addView(button("Open phone battery usage") { launch(Intent(Intent.ACTION_POWER_USAGE_SUMMARY)) })
        view.addView(tools)
        view.addView(check("Check Error Log and Battery Usage",Diagnostics.enabled(this)){Diagnostics.enable(this,it);if(it)BatteryLog.sample(this,"Logging started");update(it)})
        update(Diagnostics.enabled(this))
        AlertDialog.Builder(this).setTitle("About").setView(ScrollView(this).apply{addView(view)}).setPositiveButton("Close",null).show()
    }
}
