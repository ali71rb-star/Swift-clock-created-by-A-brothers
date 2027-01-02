@file:Suppress("DEPRECATION")
package com.abrothers.swiftclock
import android.app.AlertDialog
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.View
import android.widget.*
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
class TalkingClockActivity : ScreenActivity() {
    private lateinit var cfg: Config
    private lateinit var status: TextView
    private lateinit var voiceButton: Button
    private lateinit var intervalButton: Button
    private lateinit var bellButton: Button
    private lateinit var formatBox: CheckBox
    private lateinit var muteTitle: TextView
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        cfg = Config(this)
        volumeControlStream = android.media.AudioManager.STREAM_MUSIC
        setup("Talking Clock",true)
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
                if (checked && !Scheduler.canExact(this@TalkingClockActivity)) permissionPrompt()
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
        syncControls()
    }
    override fun onResume() { super.onResume(); syncControls(); Scheduler.recover(this); Recovery.ensure(this) }
    override fun onTick() { renderStatus() }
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
    private fun changed(reschedule: Boolean = true) { if (reschedule) Scheduler.refresh(this); syncControls() }
    private fun renderStatus() {
        val now = ZonedDateTime.now()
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
        formatBox.visibility=if(cfg.voice in ClockCore.urdu)View.GONE else View.VISIBLE;formatBox.isChecked=cfg.format24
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
        val spinner = selector(ClockCore.bells.map { it.first },cfg.bell,"Chime") {}
        view.addView(spinner)
        view.addView(button("Preview Chime") { Playback.play(this,listOf("bells/${ClockCore.bells[spinner.selectedItemPosition].second}.ogg")) })
        AlertDialog.Builder(this).setTitle("Select Chime").setView(view).setNegativeButton("Cancel",null)
            .setPositiveButton("Save") { _,_ -> cfg.bell = spinner.selectedItemPosition; syncControls() }.show()
    }
    private fun showVoice(){
        val view=panel();val lang=selector(listOf("Urdu","English"),if(cfg.voice in ClockCore.urdu)0 else 1,"Language"){}
        val gender=selector(listOf("Male","Female"),if(cfg.voice in ClockCore.female||cfg.voice in ClockCore.urduFemale)1 else 0,"Voice gender"){}
        var items=listOf("ayesha");val variant=selector(listOf("Ayesha"),0,"Voice variant"){}
        view.addView(label("Select Language",14,muted));view.addView(lang);view.addView(gender);view.addView(label("Voice Variant",14,muted));view.addView(variant)
        var prior="";fun update(){val key="${lang.selectedItemPosition}:${gender.selectedItemPosition}";if(prior==key)return;prior=key;val male=gender.selectedItemPosition==0;val next=if(lang.selectedItemPosition==0)(if(male)ClockCore.urduMale else ClockCore.urduFemale)else if(male)ClockCore.male else ClockCore.female;items=next;variant.adapter=spinnerAdapter(items.map{it.replaceFirstChar(Char::uppercaseChar)});variant.setSelection(items.indexOf(cfg.voice).coerceAtLeast(0))}
        val listener=object:AdapterView.OnItemSelectedListener{override fun onNothingSelected(p:AdapterView<*>?){};override fun onItemSelected(p:AdapterView<*>?,v:View?,i:Int,id:Long){update();p?.sendAccessibilityEvent(android.view.accessibility.AccessibilityEvent.TYPE_VIEW_SELECTED)}}
        lang.onItemSelectedListener=listener;gender.onItemSelectedListener=listener;update()
        fun selected()=items.getOrElse(variant.selectedItemPosition){items.first()}
        view.addView(button("Test Voice"){val t=LocalTime.now();Playback.play(this,ClockCore.clips(t.hour,t.minute,cfg.format24,selected()))})
        AlertDialog.Builder(this).setTitle("Voices and Languages").setView(view).setNegativeButton("Cancel",null).setPositiveButton("Save"){_,_->cfg.voice=selected();changed()}.show()
    }
    private fun permissionPrompt() {
        AlertDialog.Builder(this).setTitle("Allow exact alarms")
            .setMessage("Turn on Alarms & reminders so Talking Clock can announce on the chosen minute with the screen off. The clock pauses until this access is granted.")
            .setNegativeButton("Later",null).setPositiveButton("Open Settings") { _,_ -> launchExact() }.show()
    }
}
