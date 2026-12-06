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
    private lateinit var alarmBy: Button
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        setup("Settings",false)
        column.addView(button("Permission Manager") { permissionManager() })
        alarmBy = button("") { alarmModeDialog { syncAlarmBy() } }
        column.addView(alarmBy)
        column.addView(button("About") { about() })
        syncAlarmBy()
    }
    override fun onResume() { super.onResume(); syncAlarmBy() }
    private fun syncAlarmBy() { alarmBy.text = "Set alarm by: " + if (AlarmPrefs.textMode(this)) "Text box" else "Combo boxes" }
    private fun about(){
        val view=panel()
        view.addView(label("Swift Clock Created by A Brothers 1.0",21,ink,true))
        view.addView(label("Swift Clock speaks the time in Urdu or English at the interval you choose, with optional chimes and mute hours. Its alarm manager keeps as many alarms as you like, each with its own On and Off switch, ringtone preview, custom ringtone files and repeat after dismissing. Built by the A Brothers team for blind and low vision users. Diagnostics stay on this phone unless you copy or share them.",15,muted))
        fun whatsapp(message:String){val uri=Uri.parse("https://wa.me/923477583735").buildUpon().appendQueryParameter("text",message).build();launch(Intent(Intent.ACTION_VIEW,uri))}
        view.addView(button("Contact Us"){
            val info=android.app.ActivityManager.MemoryInfo();getSystemService(android.app.ActivityManager::class.java).getMemoryInfo(info)
            val bytes=android.os.StatFs(android.os.Environment.getDataDirectory().path).totalBytes
            fun gb(n:Long)=String.format(java.util.Locale.US,"%.1f GB",n/1e9)
            val processor=if(Build.VERSION.SDK_INT>=31)Build.SOC_MANUFACTURER+" "+Build.SOC_MODEL else runCatching{java.io.File("/proc/cpuinfo").useLines{seq->seq.firstOrNull{it.startsWith("Hardware")||it.startsWith("model name")}?.substringAfter(':')?.trim()}}.getOrNull()?:Build.HARDWARE
            whatsapp("Phone: ${Build.MANUFACTURER} ${Build.MODEL}\nBrand: ${Build.BRAND}\nExact model: ${Build.MODEL}\nTotal internal storage: ${gb(bytes)}\nRAM: ${gb(info.totalMem)}\nProcessor: $processor (${Runtime.getRuntime().availableProcessors()} cores)\nAndroid: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\n\nNote: This information is collected only for technical purposes and fixing issues. It has no other purpose.")
        })
        val tools=stack()
        val entries=label("",13,ink).apply{setTextIsSelectable(true)}
        val log=ScrollView(this).apply{addView(entries)}
        fun update(on:Boolean){tools.visibility=if(on)View.VISIBLE else View.GONE;if(on)entries.text=Diagnostics.report(this)}
        tools.addView(log,LinearLayout.LayoutParams(-1,dp(160)))
        tools.addView(button("Copy") {
            getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText("Talking Clock diagnostics",Diagnostics.report(this)))
            Toast.makeText(this,"Diagnostics copied",Toast.LENGTH_SHORT).show()
        })
        tools.addView(button("Share") { if(!Diagnostics.hasErrors(this))Toast.makeText(this,"No errors recorded",Toast.LENGTH_SHORT).show() else {entries.text=Diagnostics.report(this);whatsapp(entries.text.toString())} })
        tools.addView(button("Clear") { Diagnostics.clear(this);update(true) })
        view.addView(tools)
        view.addView(check("Check Error Log",Diagnostics.enabled(this)){Diagnostics.enable(this,it);update(it)})
        update(Diagnostics.enabled(this))
        AlertDialog.Builder(this).setTitle("About").setView(ScrollView(this).apply{addView(view)}).setPositiveButton("Close",null).show()
    }
}
