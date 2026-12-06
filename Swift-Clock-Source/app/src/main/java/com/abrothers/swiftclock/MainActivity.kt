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
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.*
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
class MainActivity : Activity() {
    private lateinit var cfg: Config
    private lateinit var column: LinearLayout
    private lateinit var clock: TextView
    private lateinit var status: TextView
    private lateinit var voiceButton: Button
    private lateinit var intervalButton: Button
    private lateinit var bellButton: Button
    private lateinit var formatBox: CheckBox
    private lateinit var muteTitle: TextView
    private val handler = Handler(Looper.getMainLooper())
    private val ink = Color.rgb(20, 40, 55)
    private val muted = Color.rgb(74, 94, 108)
    private val teal = Color.rgb(0, 100, 91)
    private val bg = Color.rgb(237, 244, 246)
    private val hero = Color.rgb(18, 42, 53)
    private val tick = object : Runnable {
        override fun run() {
            renderStatus()
            handler.postAtTime(this, SystemClock.uptimeMillis() + (1000L - System.currentTimeMillis() % 1000L))
        }
    }
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        cfg = Config(this)
        volumeControlStream = android.media.AudioManager.STREAM_MUSIC
        val edgeToEdge = configureWindow()
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(bg) }
        val header = row().apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(18),dp(12),dp(18),dp(12)); setBackgroundColor(hero) }
        val title = label("Swift Clock",23,Color.WHITE,true)
        header.addView(title,LinearLayout.LayoutParams(0,-2,1f))
        clock = label("",17,Color.rgb(179,246,225),true).apply { gravity = Gravity.END; typeface = Typeface.MONOSPACE; setPadding(dp(8),0,0,0) }
        header.addView(clock)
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
        if(Build.VERSION.SDK_INT>=30)root.post { if(root.isAttachedToWindow)runCatching{root.windowInsetsController?.setSystemBarsAppearance(WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS or WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS)}.onFailure{Diagnostics.error(this,"System bar setup unavailable",it)} }
        val main = card("ANNOUNCEMENTS")
        val enable = Switch(this).apply {
            text = "Use Talking Clock"; textSize = 18f; setTextColor(ink); typeface = Typeface.DEFAULT_BOLD
            minHeight = dp(48); switchPadding = dp(12); isChecked = cfg.enabled
            thumbTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked),intArrayOf()), intArrayOf(teal,Color.GRAY))
            trackTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked),intArrayOf()), intArrayOf(0xff8bcbbf.toInt(),0xffb7c3c7.toInt()))
            setOnCheckedChangeListener { _, checked ->
                cfg.enabled = checked
                if (!checked) Playback.stop()
                changed()
                if (checked && !Scheduler.canExact(this@MainActivity)) permissionPrompt()
            }
        }
        main.addView(enable)
        status = label("",14,muted).apply { setPadding(0,dp(4),0,dp(8)) }
        main.addView(status)
        voiceButton = button("") { showVoice() }; main.addView(voiceButton)
        formatBox=check("Use 24 Hour Format",cfg.format24) { cfg.format24 = it; changed(false) };main.addView(formatBox)
        intervalButton = button("") { chooseInterval() }; main.addView(intervalButton)
        val sound = card("CHIME")
        sound.addView(check("Play Chime Before Time",cfg.chime) { cfg.chime = it; syncControls() })
        bellButton = button("") { chooseBell() }; sound.addView(bellButton)
        val schedule = card("MUTE HOURS")
        muteTitle = schedule.getChildAt(0) as TextView
        schedule.addView(button("Mute Hours") { muteHours() })
        val alarm = card("ALARM")
        alarm.addView(button("Alarms") { startActivity(Intent(this,AlarmListActivity::class.java)) })
        val settings = card("SETTINGS")
        settings.addView(button("Permission Manager") { permissionManager(false) })
        settings.addView(button("About") { about() })
        syncControls()
        val first = getSharedPreferences("hub",0)
        if (!first.getBoolean("asked",false)) {
            first.edit().putBoolean("asked",true).apply()
            column.post { if (!isFinishing && !isDestroyed) permissionManager(true) }
        }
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
    override fun onResume() { super.onResume(); syncControls(); Scheduler.recover(this); Recovery.ensure(this); runCatching { AlarmStore.scheduleAll(this) }; handler.removeCallbacks(tick); tick.run() }
    override fun onPause() { handler.removeCallbacks(tick); super.onPause() }
    private fun mutedList():String{val hours=(0..23).filter{cfg.isMuted(it)};if(hours.isEmpty())return "";val f=DateTimeFormatter.ofPattern(if(cfg.format24)"HH:mm" else "h a",java.util.Locale.US);return "  "+hours.joinToString(", "){LocalTime.of(it,0).format(f)}}
    private fun muteHours(){
        val fmt=DateTimeFormatter.ofPattern("h:mm a",Locale.US)
        val checked=BooleanArray(24){cfg.isMuted(it)}
        val labels=Array(24){h->LocalTime.of(h,0).format(fmt)+" – "+LocalTime.of((h+1)%24,0).format(fmt)}
        AlertDialog.Builder(this).setTitle("Mute Hours").setMultiChoiceItems(labels,checked){_,i,on->checked[i]=on}
            .setNegativeButton("Cancel",null).setPositiveButton("OK"){_,_->
                cfg.muted=(0..23).fold(0){m,i->if(checked[i])m or (1 shl i) else m};changed()
            }.show()
    }
    private fun about(){
        val view=panel()
        view.addView(label("Swift Clock Created by A Brothers 1.0",21,ink,true))
        view.addView(label("Urdu and English talking clock with custom intervals, chimes and mute hours, plus an alarm with custom ringtones and repeat. Diagnostics stay on this phone unless you copy or share them.",15,muted))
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
    private fun changed(reschedule: Boolean = true) { if (reschedule) Scheduler.refresh(this); syncControls() }
    private fun renderStatus() {
        val now = ZonedDateTime.now()
        clock.text = now.format(DateTimeFormatter.ofPattern(if (cfg.format24) "HH:mm:ss" else "h:mm:ss a",Locale.US))
        val message = when {
            !cfg.enabled -> "Automatic announcements are off."
            !Scheduler.canExact(this) -> "Paused  Allow Alarms & reminders to start."
            else -> cfg.next(now.toInstant())?.let { next ->
                val time = next.format(DateTimeFormatter.ofPattern(if (cfg.format24) "HH:mm" else "h:mm a",Locale.US))
                val day = if (now.toLocalDate() == next.toLocalDate()) "today" else if (now.toLocalDate().plusDays(1) == next.toLocalDate()) "tomorrow" else next.format(DateTimeFormatter.ofPattern("EEE, MMM d",Locale.US))
                "Next announcement: $time  $day"
            } ?: "All hours are muted."
        }
        if (status.text.toString() != message) status.text = message
    }
    private fun syncControls() {
        voiceButton.text = "Voices and Languages  ${cfg.voice.replaceFirstChar { it.uppercaseChar() }}"
        intervalButton.text = "Select Interval  ${intervalName(cfg.interval)}"
        bellButton.text = "Select Chime  ${ClockCore.bells[cfg.bell].first}"
        bellButton.isEnabled = cfg.chime
        muteTitle.text = "MUTE HOURS"+mutedList()
        formatBox.visibility=if(cfg.voice=="ayesha")View.GONE else View.VISIBLE;formatBox.isChecked=cfg.format24
        intervalButton.isEnabled=true
        renderStatus()
    }
    private fun intervalName(value: Int) = if (value == 60) "1 hour" else "$value minutes"
    private fun chooseInterval(){
        val options=ClockCore.intervals.map(::intervalName)+"Custom"
        AlertDialog.Builder(this).setTitle("Select Interval").setItems(options.toTypedArray()){_,i->
            if(i<ClockCore.intervals.size){cfg.interval=ClockCore.intervals[i];changed()}else{
                val v=panel();val h=EditText(this).apply{hint="Hour";inputType=2};val m=EditText(this).apply{hint="Minute";inputType=2};v.addView(h);v.addView(m)
                val d=AlertDialog.Builder(this).setTitle("Custom Interval").setView(v).setPositiveButton("OK",null).setNegativeButton("Cancel",null).show()
                d.getButton(-1).setOnClickListener{val x=h.text.toString().toIntOrNull()?:0;val y=m.text.toString().toIntOrNull()?:0;if(x in 0..23 && y in 0..59 && x+y>0){cfg.interval=x*60+y;changed();d.dismiss()}else m.error="Enter a duration between 1 minute and 23 hours 59 minutes"}
            }
        }.show()
    }
    private fun chooseBell() {
        val view = panel()
        val spinner = selector(ClockCore.bells.map { it.first },cfg.bell) {}
        view.addView(spinner)
        view.addView(button("Preview Chime") { Playback.play(this,listOf("bells/${ClockCore.bells[spinner.selectedItemPosition].second}.ogg")) })
        AlertDialog.Builder(this).setTitle("Select Chime").setView(view).setNegativeButton("Cancel",null)
            .setPositiveButton("Save") { _,_ -> cfg.bell = spinner.selectedItemPosition; syncControls() }.show()
    }
    private fun showVoice(){
        val view=panel();val lang=selector(listOf("Urdu","English"),if(cfg.voice=="ayesha")0 else 1){}
        val gender=selector(listOf("Male","Female"),if(cfg.voice in ClockCore.female)1 else 0){}
        var items=listOf("ayesha");val variant=selector(listOf("Ayesha"),0){}
        view.addView(label("Select Language",14,muted));view.addView(lang);view.addView(gender);view.addView(label("Voice Variant",14,muted));view.addView(variant)
        var prior="";fun update(){val key="${lang.selectedItemPosition}:${gender.selectedItemPosition}";if(prior==key)return;prior=key;val next=if(lang.selectedItemPosition==0)listOf("ayesha")else if(gender.selectedItemPosition==0)ClockCore.male else ClockCore.female;items=next;gender.visibility=if(lang.selectedItemPosition==0)View.GONE else View.VISIBLE;variant.adapter=spinnerAdapter(items.map{it.replaceFirstChar(Char::uppercaseChar)});variant.setSelection(items.indexOf(cfg.voice).coerceAtLeast(0))}
        val listener=object:AdapterView.OnItemSelectedListener{override fun onNothingSelected(p:AdapterView<*>?){};override fun onItemSelected(p:AdapterView<*>?,v:View?,i:Int,id:Long){update()}}
        lang.onItemSelectedListener=listener;gender.onItemSelectedListener=listener;update()
        fun selected()=items.getOrElse(variant.selectedItemPosition){items.first()}
        view.addView(button("Test Voice"){val t=LocalTime.now();Playback.play(this,ClockCore.clips(t.hour,t.minute,cfg.format24,selected()))})
        AlertDialog.Builder(this).setTitle("Voices and Languages").setView(view).setNegativeButton("Cancel",null).setPositiveButton("Save"){_,_->cfg.voice=selected();changed()}.show()
    }
    private fun permissionManager(initial:Boolean){
        val view=panel()
        fun item(text:String,action:()->Unit){view.addView(button(text,action))}
        if(Build.VERSION.SDK_INT in 31..32||(Build.VERSION.SDK_INT>=33&&!Scheduler.canExact(this)))item(if(Scheduler.canExact(this))"Alarms and reminders allowed" else "Allow alarms and reminders"){launchExact()}
        if(Build.VERSION.SDK_INT>=33)item("Notifications permission") { requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS),56) }
        item("Battery optimization and Unrestricted settings"){launch(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))}
        AutoStart.intent(this)?.let { target->item("Background Auto Start"){launch(target)} }
        view.addView(label(AutoStart.guidance(),13,muted))
        val b=AlertDialog.Builder(this).setTitle("Permission Manager").setView(ScrollView(this).apply{addView(view)}).setNegativeButton("Close",null)
        if(initial && !Scheduler.canExact(this))b.setPositiveButton("Allow exact alarms"){_,_->launchExact()}
        b.show()
    }
    override fun onRequestPermissionsResult(request:Int,permissions:Array<out String>,grants:IntArray){
        super.onRequestPermissionsResult(request,permissions,grants)
        for(i in permissions.indices)if(grants.getOrNull(i)!=0)Diagnostics.error(this,"Permission not granted: ${permissions[i]}")
    }
    private fun permissionPrompt() {
        AlertDialog.Builder(this).setTitle("Allow exact alarms")
            .setMessage("Turn on Alarms & reminders so Talking Clock can announce on the chosen minute with the screen off. The clock pauses until this access is granted.")
            .setNegativeButton("Later",null).setPositiveButton("Open Settings") { _,_ -> launchExact() }.show()
    }
    private fun details() = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:$packageName"))
    private fun launchExact() { if (Build.VERSION.SDK_INT >= 31) launch(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,Uri.parse("package:$packageName"))) }
    private fun launch(intent: Intent) {
        try { startActivity(intent) } catch (e: Exception) {
            Diagnostics.error(this,"Opening app or permission settings",e)
            try { startActivity(details()) } catch (fallback: Exception) { Diagnostics.error(this,"Opening app details",fallback);Toast.makeText(this,"Open Settings then Apps then Swift Clock Created by A Brothers",Toast.LENGTH_LONG).show() }
        }
    }
    private fun dp(value: Int) = (value * resources.displayMetrics.density + .5f).toInt()
    private fun stack() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private fun row() = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    private fun label(value: String,size: Int,color: Int,bold: Boolean = false) = TextView(this).apply {
        text = value; textSize = size.toFloat(); setTextColor(color); if (bold) typeface = Typeface.DEFAULT_BOLD
    }
    private fun card(title: String): LinearLayout {
        val view = stack().apply {
            background = GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = dp(16).toFloat() }
            setPadding(dp(15),dp(13),dp(15),dp(13))
        }
        val p = LinearLayout.LayoutParams(-1,-2).apply { bottomMargin = dp(12) }
        column.addView(view,p)
        view.addView(label(title,12,teal,true).apply { letterSpacing = .1f; setPadding(0,0,0,dp(6)) })
        return view
    }
    private fun panel() = stack().apply { setPadding(dp(20),dp(8),dp(20),dp(8)); isFocusableInTouchMode = true }
    private fun check(value: String,checked: Boolean,change: (Boolean) -> Unit) = CheckBox(this).apply {
        text = value; isChecked = checked; textSize = 16f; setTextColor(ink); minHeight = dp(48)
        setOnCheckedChangeListener { _,on -> change(on) }
    }
    private fun button(value: String, action: () -> Unit) = Button(this).apply {
        text = value; isAllCaps = false; gravity = Gravity.START or Gravity.CENTER_VERTICAL; textSize = 15f; minHeight = dp(48)
        setTextColor(ColorStateList(arrayOf(intArrayOf(-android.R.attr.state_enabled),intArrayOf()),intArrayOf(0xff596971.toInt(),teal)))
        backgroundTintList = ColorStateList.valueOf(0xffe3f2ef.toInt()); setOnClickListener { action() }
    }
    private fun spinnerAdapter(names: List<String>) = ArrayAdapter(this,android.R.layout.simple_spinner_item,names).apply { setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
    private fun selector(names: List<String>, index: Int, action: (Int)->Unit) = Spinner(this,Spinner.MODE_DROPDOWN).apply {
        adapter = spinnerAdapter(names); minimumHeight = dp(48); setSelection(index)
        onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?,v: View?,position: Int,id: Long) { action(position) }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
    }
}
