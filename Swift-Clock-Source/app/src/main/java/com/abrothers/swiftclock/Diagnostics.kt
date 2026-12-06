package com.abrothers.swiftclock
import android.content.Context
import android.content.ComponentName
import android.content.Intent
import android.os.Build
import android.util.Log
import java.time.Instant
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
    @Synchronized fun clear(c:Context){ File(storage(c).filesDir,"error_log.txt").delete() }
    @Synchronized fun hasErrors(c:Context)=File(storage(c).filesDir,"error_log.txt").length()>0
    @Synchronized fun report(c:Context):String {
        val f=File(storage(c).filesDir,"error_log.txt")
        return "Swift Clock Created by A Brothers ${c.packageManager.getPackageInfo(c.packageName,0).versionName}\nManufacturer: ${Build.MANUFACTURER}\nBrand/model: ${Build.BRAND} ${Build.MODEL}\nDevice: ${Build.DEVICE}\nAndroid ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\nBuild: ${Build.DISPLAY}\nExact alarms: ${Scheduler.canExact(c)}\nBattery exempt: ${c.getSystemService(android.os.PowerManager::class.java)?.isIgnoringBatteryOptimizations(c.packageName)}\nTime zone: ${java.time.ZoneId.systemDefault().id}\n\n"+(if(f.exists()) f.readText() else "No errors recorded.")
    }
}
class ClockApp:android.app.Application(){
    override fun onCreate(){ super.onCreate();val previous=Thread.getDefaultUncaughtExceptionHandler();Thread.setDefaultUncaughtExceptionHandler { t,e->Diagnostics.error(this,"Uncaught app error (${t.name})",e);previous?.uncaughtException(t,e) } }
}
internal object AutoStart {
    private val components=listOf(
        "com.miui.securitycenter/com.miui.permcenter.autostart.AutoStartManagementActivity",
        "com.coloros.safecenter/com.coloros.safecenter.permission.startup.StartupAppListActivity",
        "com.oplus.safecenter/com.oplus.safecenter.startupapp.StartupAppListActivity",
        "com.vivo.permissionmanager/com.vivo.permissionmanager.activity.BgStartUpManagerActivity",
        "com.iqoo.secure/com.iqoo.secure.ui.phoneoptimize.BgStartUpManager",
        "com.huawei.systemmanager/com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity",
        "com.transsion.phonemaster/com.transsion.phonemaster.ui.autostart.AutoStartActivity"
    )
    private val brand get()=(Build.MANUFACTURER+" "+Build.BRAND).lowercase(java.util.Locale.ROOT)
    private fun prefixes():List<String> = when { listOf("xiaomi","redmi","poco").any{it in brand}->listOf("com.miui");listOf("oppo","realme","oneplus").any{it in brand}->listOf("com.coloros","com.oplus");listOf("vivo","iqoo").any{it in brand}->listOf("com.vivo","com.iqoo");"huawei" in brand||"honor" in brand->listOf("com.huawei");listOf("itel","infinix","tecno","transsion").any{it in brand}->listOf("com.transsion");else->emptyList() }
    fun guidance():String=when {listOf("xiaomi","redmi","poco").any{it in brand}->"On this phone allow Background Auto Start and set Battery saver to No restrictions";"samsung" in brand->"On this phone add Swift Clock Created by A Brothers to Never auto sleeping apps and select Unrestricted battery use"; listOf("vivo","iqoo").any{it in brand}->"On this phone allow background start in iManager and unrestricted battery use"; listOf("oppo","realme","oneplus").any{it in brand}->"On this phone allow auto launch and background activity in app battery settings"; else->"Allow exact alarms and set Swift Clock Created by A Brothers battery use to Unrestricted if available" }
    fun intent(c:Context):Intent?=components.asSequence().filter { s->prefixes().any{s.startsWith(it)} }.map { Intent().setComponent(ComponentName.unflattenFromString(it)) }.firstOrNull {
        try { val a=c.packageManager.resolveActivity(it,0)?.activityInfo; a!=null && a.exported && a.enabled && (a.permission==null || c.checkSelfPermission(a.permission)==0) } catch(_:Exception){ false }
    }
}
