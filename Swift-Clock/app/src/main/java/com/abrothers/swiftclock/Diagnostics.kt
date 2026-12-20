package com.abrothers.swiftclock
import android.content.Context
import android.content.ComponentName
import android.content.Intent
import android.os.Build
import android.util.Log
import java.io.File
internal object Diagnostics {
    private fun storage(c:Context)=c.createDeviceProtectedStorageContext()
    private fun prefs(c:Context)=storage(c).getSharedPreferences("diagnostics",0)
    fun enabled(c:Context)=prefs(c).getBoolean("enabled",false)
    fun enable(c:Context,on:Boolean){prefs(c).edit().putBoolean("enabled",on).apply()}
    @Synchronized fun error(c:Context,tag:String,e:Throwable?=null){
        try {
            if(!enabled(c))return
            val f=File(storage(c).filesDir,"error_log.txt")
            val text="${java.time.ZonedDateTime.now().format(java.time.format.DateTimeFormatter.ISO_OFFSET_DATE_TIME)} [${java.time.ZoneId.systemDefault()}] • $tag\n"+(e?.let { Log.getStackTraceString(it).replace(Regex("content://[^\\s]+"),"[local audio URI]") }?:"")+"\n"
            if(f.length()>100000L) f.writeText(f.readText().takeLast(70000));f.appendText(text)
        } catch(_:Exception) { }
    }
    @Synchronized fun clear(c:Context){ File(storage(c).filesDir,"error_log.txt").delete();BatteryLog.clear(c) }
    @Synchronized fun hasErrors(c:Context)=File(storage(c).filesDir,"error_log.txt").length()>0||BatteryLog.exists(c)
    @Synchronized fun report(c:Context):String {
        val f=File(storage(c).filesDir,"error_log.txt")
        return "Swift Clock Created by A Brothers ${c.packageManager.getPackageInfo(c.packageName,0).versionName}\nManufacturer: ${Build.MANUFACTURER}\nBrand/model: ${Build.BRAND} ${Build.MODEL}\nDevice: ${Build.DEVICE}\nAndroid ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\nBuild: ${Build.DISPLAY}\nExact alarms: ${Scheduler.canExact(c)}\nBattery exempt: ${c.getSystemService(android.os.PowerManager::class.java)?.isIgnoringBatteryOptimizations(c.packageName)}\nTime zone: ${java.time.ZoneId.systemDefault().id}\n\n"+(if(f.exists()) f.readText() else "No errors recorded.")+"\n\n"+BatteryLog.report(c)+"\n\n"+BatteryTalk.sensors(c)
    }
}
class ClockApp:android.app.Application(){
    override fun onCreate(){ super.onCreate();val previous=Thread.getDefaultUncaughtExceptionHandler();Thread.setDefaultUncaughtExceptionHandler { t,e->Diagnostics.error(this,"Uncaught app error (${t.name})",e);previous?.uncaughtException(t,e) } }
}
internal object AutoStart {
    private class Entry(val brands:List<String>,val name:String,val components:List<String>,val guide:String)
    private val entries=listOf(
        Entry(listOf("xiaomi","redmi","poco"),"Xiaomi, Redmi, POCO",listOf("com.miui.securitycenter/com.miui.permcenter.autostart.AutoStartManagementActivity"),"Turn on Autostart for this app, choose No restrictions in Battery saver, then in Other permissions allow Display pop-up windows while running in the background and Show on Lock screen."),
        Entry(listOf("samsung"),"Samsung",listOf("com.samsung.android.lool/com.samsung.android.sm.battery.ui.BatteryActivity","com.samsung.android.lool/com.samsung.android.sm.ui.battery.BatteryActivity","com.samsung.android.sm_cn/com.samsung.android.sm.ui.battery.BatteryActivity"),"Open Battery, then Background usage limits, then Never auto sleeping apps and add this app. Also set its battery use to Unrestricted."),
        Entry(listOf("oppo","realme","oneplus"),"Oppo, Realme, OnePlus",listOf("com.coloros.safecenter/com.coloros.safecenter.permission.startup.StartupAppListActivity","com.coloros.safecenter/com.coloros.safecenter.startupapp.StartupAppListActivity","com.oplus.safecenter/com.oplus.safecenter.startupapp.StartupAppListActivity","com.oneplus.security/com.oneplus.security.chainlaunch.view.ChainLaunchAppListActivity"),"Allow Auto launch and Background activity for this app, set its battery usage to Allow background activity, and allow Display over other apps."),
        Entry(listOf("vivo","iqoo"),"Vivo, iQOO",listOf("com.vivo.abe/com.vivo.applicationbehaviorengine.ui.ExcessivePowerManagerActivity","com.vivo.permissionmanager/com.vivo.permissionmanager.activity.BgStartUpManagerActivity","com.iqoo.secure/com.iqoo.secure.ui.phoneoptimize.BgStartUpManager","com.iqoo.secure/com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity"),"Allow Background startup for this app, set its battery use to High background power consumption, then in Permissions allow Display pop-up windows while running in the background and Lock screen display."),
        Entry(listOf("infinix","tecno","itel","transsion"),"Infinix, Tecno, itel",listOf("com.transsion.phonemaster/com.cyin.himgr.autostart.AutoStartActivity","com.transsion.phonemaster/com.transsion.phonemaster.ui.autostart.AutoStartActivity","com.itel.autostart/com.itel.autostart.AutoStartActivity"),"Open Phone Master or Phone Manager, allow Auto start for this app and lock it in Recent apps."),
        Entry(listOf("huawei","honor"),"Huawei, Honor",listOf("com.huawei.systemmanager/com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity","com.huawei.systemmanager/com.huawei.systemmanager.optimize.process.ProtectActivity"),"Turn off Manage automatically for this app and allow Auto launch, Secondary launch and Run in background."),
        Entry(listOf("asus"),"Asus",listOf("com.asus.mobilemanager/com.asus.mobilemanager.autostart.AutoStartActivity","com.asus.mobilemanager/com.asus.mobilemanager.powersaver.PowerSaverSettings"),"Allow Auto start for this app in Mobile Manager."),
        Entry(listOf("nokia","hmd"),"Nokia, HMD",listOf("com.evenwell.powersaving.g3/com.evenwell.powersaving.g3.exception.PowerSaverExceptionActivity"),"Add this app to the power saver exceptions list.")
    )
    private val brand get()=(Build.MANUFACTURER+" "+Build.BRAND).lowercase(java.util.Locale.ROOT)
    private fun current():Entry?=entries.firstOrNull{e->e.brands.any{it in brand}}
    fun intent(c:Context):Intent?=current()?.components?.asSequence()?.map{Intent().setComponent(ComponentName.unflattenFromString(it))}?.firstOrNull{
        try{val a=c.packageManager.resolveActivity(it,0)?.activityInfo;a!=null&&a.exported&&a.enabled&&(a.permission==null||c.checkSelfPermission(a.permission)==0)}catch(_:Exception){false}
    }
    fun label():String="${current()?.name?:"Phone"}: open Auto Start and battery manager"
    fun guidance():String="On this phone: "+(current()?.guide?:"Set Battery use for Swift Clock Created by A Brothers to Unrestricted and keep Alarms and notifications allowed.")
}
