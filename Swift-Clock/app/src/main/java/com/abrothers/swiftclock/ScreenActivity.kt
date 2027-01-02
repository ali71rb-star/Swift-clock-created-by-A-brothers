@file:Suppress("DEPRECATION")
package com.abrothers.swiftclock
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.*
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
open class ScreenActivity : Activity() {
    protected lateinit var column: LinearLayout
    protected var clock: TextView? = null
    protected val ink = Color.rgb(20, 40, 55)
    protected val muted = Color.rgb(74, 94, 108)
    protected val teal = Color.rgb(0, 100, 91)
    protected val bg = Color.rgb(237, 244, 246)
    protected val hero = Color.rgb(18, 42, 53)
    private val handler = Handler(Looper.getMainLooper())
    private var ticking = false
    private val tickRunner = object : Runnable {
        override fun run() {
            clock?.text = ZonedDateTime.now().format(DateTimeFormatter.ofPattern(if (Config(this@ScreenActivity).format24) "HH:mm:ss" else "h:mm:ss a",Locale.US))
            onTick()
            handler.postAtTime(this, SystemClock.uptimeMillis() + (1000L - System.currentTimeMillis() % 1000L))
        }
    }
    protected open fun onTick() {}
    protected fun setup(title: String, showClock: Boolean) {
        val edgeToEdge = configureWindow()
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(bg) }
        val header = row().apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(18),dp(12),dp(18),dp(12)); setBackgroundColor(hero) }
        header.addView(label(title,23,Color.WHITE,true).apply { isFocusable = true },LinearLayout.LayoutParams(0,-2,1f))
        if (showClock) {
            clock = label("",17,Color.rgb(179,246,225),true).apply { gravity = Gravity.END; typeface = Typeface.MONOSPACE; setPadding(dp(8),0,0,0) }
            header.addView(clock)
        }
        root.addView(header)
        val scroll = ScrollView(this).apply { isFillViewport = true }
        root.addView(scroll,LinearLayout.LayoutParams(-1,0,1f))
        column = stack().apply { setPadding(dp(14),dp(14),dp(14),dp(18)) }
        scroll.addView(column)
        if (edgeToEdge && Build.VERSION.SDK_INT >= 30) {
            root.setOnApplyWindowInsetsListener { _, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                header.setPadding(dp(18)+bars.left,dp(12)+bars.top,dp(18)+bars.right,dp(12))
                scroll.setPadding(bars.left,0,bars.right,bars.bottom)
                insets
            }
        }
        setContentView(root)
        if (Build.VERSION.SDK_INT >= 30) root.post { if (root.isAttachedToWindow) runCatching { root.windowInsetsController?.setSystemBarsAppearance(WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS or WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS) }.onFailure { Diagnostics.error(this,"System bar setup unavailable",it) } }
    }
    private fun configureWindow(): Boolean {
        var edgeToEdge = false
        try {
            window.statusBarColor = hero
            window.navigationBarColor = bg
            if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
            if (Build.VERSION.SDK_INT >= 30) {
                window.setDecorFitsSystemWindows(false)
                edgeToEdge = true
            } else {
                window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
            }
        } catch (e: RuntimeException) {
            Diagnostics.error(this,"System bar setup unavailable",e)
        } catch (e: LinkageError) {
            Diagnostics.error(this,"System bar API unavailable",e)
        }
        return edgeToEdge
    }
    override fun onResume() {
        super.onResume()
        if (clock != null && !ticking) { ticking = true; tickRunner.run() }
    }
    override fun onPause() {
        handler.removeCallbacks(tickRunner); ticking = false
        super.onPause()
    }
    protected fun batteryAllowed(): Boolean = Build.VERSION.SDK_INT < 23 || try { getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName) } catch (_: Exception) { false }
    protected fun notificationsAllowed(): Boolean = Build.VERSION.SDK_INT < 33 || checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == 0
    protected fun exactNeeded(): Boolean = Build.VERSION.SDK_INT in 31..32 && AlarmPrefs.enabled(this) && !Scheduler.canExact(this)
    protected fun overlayNeeded(): Boolean = Build.VERSION.SDK_INT >= 23 && AlarmPrefs.enabled(this) && AlarmPrefs.popup(this) && !Settings.canDrawOverlays(this)
    protected fun fullScreenNeeded(): Boolean = Build.VERSION.SDK_INT >= 34 && AlarmPrefs.enabled(this) && AlarmPrefs.popup(this) && !getSystemService(android.app.NotificationManager::class.java).canUseFullScreenIntent()
    protected fun overlayIntent() = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:$packageName"))
    protected fun fullScreenIntent() = Intent("android.settings.MANAGE_APP_USE_FULL_SCREEN_INTENT",Uri.parse("package:$packageName"))
    protected fun requestBattery(code: Int) {
        if (Build.VERSION.SDK_INT < 23) return
        try { startActivityForResult(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,Uri.parse("package:$packageName")),code) }
        catch (e: Exception) { Diagnostics.error(this,"Battery request",e); launch(details()) }
    }
    protected fun details() = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:$packageName"))
    protected fun launchExact() { if (Build.VERSION.SDK_INT >= 31) launch(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,Uri.parse("package:$packageName"))) }
    protected fun launch(intent: Intent) {
        try { startActivity(intent) } catch (e: Exception) {
            Diagnostics.error(this,"Opening app or permission settings",e)
            try { startActivity(details()) } catch (fallback: Exception) { Diagnostics.error(this,"Opening app details",fallback);Toast.makeText(this,"Open Settings then Apps then Swift Clock Created by A Brothers",Toast.LENGTH_LONG).show() }
        }
    }
    protected fun permissionManager() {
        val view = panel()
        fun item(text: String, action: () -> Unit) { view.addView(button(text,action)) }
        if (Build.VERSION.SDK_INT >= 33) item(if (notificationsAllowed()) "Notifications: allowed" else "Allow notifications") { requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS),56) }
        if (Build.VERSION.SDK_INT in 31..32 && AlarmPrefs.enabled(this)) item(if (Scheduler.canExact(this)) "Alarms and reminders: allowed" else "Allow alarms and reminders") { launchExact() }
        if (Build.VERSION.SDK_INT >= 23 && AlarmPrefs.enabled(this)) item(if (Settings.canDrawOverlays(this)) "Display over other apps: allowed" else "Allow display over other apps") { launch(overlayIntent()) }
        if (Build.VERSION.SDK_INT >= 34 && AlarmPrefs.enabled(this)) item(if (fullScreenNeeded()) "Allow full screen alarm" else "Full screen alarm: allowed") { launch(fullScreenIntent()) }
        if (Build.VERSION.SDK_INT >= 23) item(if (batteryAllowed()) "Battery: always allowed to run" else "Allow always running in background") { requestBattery(701) }
        AutoStart.intent(this)?.let { target -> item(AutoStart.label()) { launch(target) } }
        item("Open app settings") { launch(details()) }
        view.addView(label(AutoStart.guidance(),13,muted))
        AlertDialog.Builder(this).setTitle("Permission Manager").setView(ScrollView(this).apply { addView(view) }).setNegativeButton("Close",null).show()
    }
    protected fun alarmSettingsDialog() {
        val view = panel()
        val mode = selector(listOf("Combo boxes","Text box"),if (AlarmPrefs.textMode(this)) 1 else 0,"Set alarm by") {}
        view.addView(label("Set alarm by",14,muted)); view.addView(mode)
        val boost = check("Increase alarm volume if ringtone volume is low",AlarmPrefs.boost(this)) {}
        view.addView(boost)
        val popup = check("Show alarm popup",AlarmPrefs.popup(this)) {}
        view.addView(popup)
        view.addView(label("When on, the Stop and Dismiss popup appears on a locked, dark or active screen. When off, the volume buttons control the alarm.",13,muted))
        val volumeStop = check("Stop alarm on volume button",AlarmPrefs.volumeStop(this)) {}
        view.addView(volumeStop)
        val group = stack().apply { visibility = if (volumeStop.isChecked) View.VISIBLE else View.GONE }
        val action = selector(listOf("Stop alarm","Dismiss alarm"),if (AlarmPrefs.volumeAction(this) == "dismiss") 1 else 0,"Volume button action") {}
        group.addView(label("When a volume button is pressed",14,muted)); group.addView(action)
        group.addView(label("Dismiss lets the repeat alarm ring again. Stop ends this alarm for the day.",13,muted))
        view.addView(group)
        volumeStop.setOnCheckedChangeListener { _, on -> group.visibility = if (on) View.VISIBLE else View.GONE }
        popup.setOnCheckedChangeListener { _, on -> if (!on) volumeStop.isChecked = true }
        AlertDialog.Builder(this).setTitle("Alarm Settings").setView(ScrollView(this).apply { addView(view) }).setNegativeButton("Cancel",null)
            .setPositiveButton("Save") { _,_ ->
                AlarmPrefs.setTextMode(this,mode.selectedItemPosition == 1)
                AlarmPrefs.save(this,boost.isChecked,popup.isChecked,volumeStop.isChecked || !popup.isChecked,if (action.selectedItemPosition == 1) "dismiss" else "stop")
            }.show()
    }
    protected fun dp(value: Int) = (value * resources.displayMetrics.density + .5f).toInt()
    protected fun stack() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    protected fun row() = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    protected fun label(value: String,size: Int,color: Int,bold: Boolean = false) = TextView(this).apply {
        text = value; textSize = size.toFloat(); setTextColor(color); if (bold) typeface = Typeface.DEFAULT_BOLD
    }
    protected fun card(title: String): LinearLayout {
        val view = stack().apply {
            background = GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = dp(16).toFloat() }
            setPadding(dp(15),dp(13),dp(15),dp(13))
        }
        val p = LinearLayout.LayoutParams(-1,-2).apply { bottomMargin = dp(12) }
        column.addView(view,p)
        view.addView(label(title,12,teal,true).apply { letterSpacing = .1f; setPadding(0,0,0,dp(6)) })
        return view
    }
    protected fun panel() = stack().apply { setPadding(dp(20),dp(8),dp(20),dp(8)); isFocusableInTouchMode = true }
    protected fun check(value: String,checked: Boolean,change: (Boolean) -> Unit) = CheckBox(this).apply {
        text = value; isChecked = checked; textSize = 16f; setTextColor(ink); minHeight = dp(48)
        setOnCheckedChangeListener { _,on -> change(on) }
    }
    protected fun button(value: String, action: () -> Unit) = Button(this).apply {
        text = value; isAllCaps = false; gravity = Gravity.START or Gravity.CENTER_VERTICAL; textSize = 15f; minHeight = dp(48)
        setTextColor(ColorStateList(arrayOf(intArrayOf(-android.R.attr.state_enabled),intArrayOf()),intArrayOf(0xff596971.toInt(),teal)))
        backgroundTintList = ColorStateList.valueOf(0xffe3f2ef.toInt()); setOnClickListener { action() }
    }
    protected fun spinnerAdapter(names: List<String>) = ArrayAdapter(this,android.R.layout.simple_spinner_item,names).apply { setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
    protected fun live(spinner: Spinner, description: String) {
        spinner.accessibilityDelegate = object : View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host,info)
                info.contentDescription = description + ", " + (spinner.selectedItem?.toString() ?: "")
            }
        }
    }
    protected fun selector(names: List<String>, index: Int, description: String, action: (Int)->Unit) = Spinner(this,Spinner.MODE_DROPDOWN).apply {
        adapter = spinnerAdapter(names); minimumHeight = dp(48); setSelection(index)
        live(this,description)
        onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?,v: View?,position: Int,id: Long) { action(position); sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_SELECTED) }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
    }
}
