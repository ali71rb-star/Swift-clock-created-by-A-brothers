@file:Suppress("DEPRECATION")
package com.abrothers.swiftclock
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
class MainActivity : ScreenActivity() {
    private var step = 0
    private val menu = mutableListOf<Button>()
    private var menuKey = ""
    private fun buildMenu() {
        val items = HomeMenu.visible(this)
        val key = items.joinToString(",") { it.id }
        if (key == menuKey) return
        menuKey = key
        menu.forEach { column.removeView(it) }
        menu.clear()
        for (item in items) {
            val b = button(item.label) { startActivity(Intent(this,item.target)) }.apply { textSize = 19f; minHeight = dp(72) }
            b.setOnLongClickListener { options(item); true }
            column.addView(b)
            menu += b
        }
    }
    private fun options(item: HomeMenu.Item) {
        val names = mutableListOf("Move up","Move down")
        if (item.id != "settings") names += "Remove from home screen"
        AlertDialog.Builder(this).setTitle(item.label).setItems(names.toTypedArray()) { _,which ->
            when (which) {
                0 -> HomeMenu.move(this,item.id,-1)
                1 -> HomeMenu.move(this,item.id,1)
                else -> HomeMenu.setHidden(this,item.id,true)
            }
            buildMenu()
        }.setNegativeButton("Cancel",null).show()
    }
    private fun first(key: String): Boolean {
        val prefs = getSharedPreferences("hub",0)
        if (prefs.getBoolean(key,false)) return false
        prefs.edit().putBoolean(key,true).apply()
        return true
    }
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        setup("Swift Clock",true)
        buildMenu()
        if (state == null) column.post { if (!isFinishing && !isDestroyed) flow() }
    }
    override fun onResume() {
        super.onResume()
        buildMenu()
        BatteryLog.sample(this,"App opened")
        Scheduler.recover(this); Recovery.ensure(this)
        runCatching { AlarmStore.scheduleAll(this) }
        BatteryTalk.sync(this)
        if (AlarmService.ringing && AlarmPrefs.popup(this)) startActivity(Intent(this,AlarmRingActivity::class.java))
    }
    private fun flow() {
        while (step < 6) {
            when (step++) {
                0 -> if (Build.VERSION.SDK_INT >= 33 && !notificationsAllowed() && first("asked_notifications")) { requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS),56); return }
                1 -> if (exactNeeded() && first("asked_exact")) {
                    try { startActivityForResult(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,Uri.parse("package:$packageName")),702); return }
                    catch (e: Exception) { Diagnostics.error(this,"Exact alarm request",e) }
                }
                2 -> if (!batteryAllowed() && first("asked_battery")) { requestBattery(703); return }
                3 -> if (overlayNeeded() && first("asked_overlay")) {
                    try { startActivityForResult(overlayIntent(),705); return }
                    catch (e: Exception) { Diagnostics.error(this,"Overlay request",e) }
                }
                4 -> if (fullScreenNeeded() && first("asked_fullscreen")) {
                    try { startActivityForResult(fullScreenIntent(),706); return }
                    catch (e: Exception) { Diagnostics.error(this,"Full screen request",e) }
                }
                5 -> {
                    val target = AutoStart.intent(this)
                    val prefs = getSharedPreferences("hub",0)
                    if (target != null && !prefs.getBoolean("autostart",false)) {
                        prefs.edit().putBoolean("autostart",true).apply()
                        AlertDialog.Builder(this).setTitle(AutoStart.label()).setMessage(AutoStart.guidance())
                            .setPositiveButton("Open") { _,_ -> try { startActivityForResult(target,704) } catch (e: Exception) { Diagnostics.error(this,"Auto start request",e); flow() } }
                            .setNegativeButton("Skip") { _,_ -> flow() }.setOnCancelListener { flow() }.show()
                        return
                    }
                }
            }
        }
        stoppedNotice()
    }
    private fun stoppedNotice() {
        if (Build.VERSION.SDK_INT < 30) return
        try {
            val prefs = getSharedPreferences("hub",0)
            val seen = prefs.getLong("stopped_seen",0L)
            val exit = getSystemService(android.app.ActivityManager::class.java).getHistoricalProcessExitReasons(packageName,0,6)
                .firstOrNull { it.reason == android.app.ApplicationExitInfo.REASON_USER_REQUESTED && it.description?.contains("stop") == true && it.timestamp > seen } ?: return
            prefs.edit().putLong("stopped_seen",exit.timestamp).apply()
            val target = AutoStart.intent(this) ?: details()
            AlertDialog.Builder(this).setTitle("Swift Clock was stopped by the phone")
                .setMessage("On " + java.time.Instant.ofEpochMilli(exit.timestamp).atZone(java.time.ZoneId.systemDefault()).format(java.time.format.DateTimeFormatter.ofPattern("dd MMM yyyy HH:mm",java.util.Locale.US)) + " the phone force stopped this app (" + (exit.description ?: "") + "). While it is stopped, alarms and announcements cannot run. " + AutoStart.guidance())
                .setPositiveButton("Open settings") { _,_ -> launch(target) }.setNegativeButton("Close",null).show()
        } catch (e: Exception) { Diagnostics.error(this,"Stop check",e) }
    }
    override fun onRequestPermissionsResult(request: Int, permissions: Array<out String>, grants: IntArray) {
        super.onRequestPermissionsResult(request,permissions,grants)
        for (i in permissions.indices) if (grants.getOrNull(i) != 0) Diagnostics.error(this,"Permission not granted: ${permissions[i]}")
        if (request == 56) flow()
    }
    override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        super.onActivityResult(request,result,data)
        if (request in 702..706) flow()
    }
}
