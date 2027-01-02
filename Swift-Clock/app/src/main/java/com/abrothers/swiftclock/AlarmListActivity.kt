@file:Suppress("DEPRECATION")
package com.abrothers.swiftclock
import android.app.AlertDialog
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.*
import org.json.JSONObject
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
class AlarmListActivity : ScreenActivity() {
    private lateinit var list: LinearLayout
    private val deleteAction = 0x7f0f0001
    private val dayNames = listOf("Sunday","Monday","Tuesday","Wednesday","Thursday","Friday","Saturday")
    private val snoozeMinutes = (1..10).toList()
    private val snoozeTimes = listOf(1,2,3,5,10)
    private val ringTimes = listOf(1,2,3,4,5,10)
    private var editing: JSONObject? = null
    private var toneButton: Button? = null
    private var preview: MediaPlayer? = null
    private var previewIndex = -1
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        volumeControlStream = android.media.AudioManager.STREAM_ALARM
        setup("Alarms",false)
        column.addView(button("Set Alarm") { edit(null) })
        column.addView(button("Alarm Settings") { alarmSettingsDialog() })
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        column.addView(list)
    }
    override fun onResume() { super.onResume(); render() }
    override fun onPause() { stopPreview(); super.onPause() }
    private fun timeText(a: JSONObject) = LocalTime.of(a.getInt("h"),a.getInt("m"),a.getInt("s")).format(DateTimeFormatter.ofPattern("h:mm:ss a",Locale.US))
    private fun details(a: JSONObject): String {
        val days = a.optInt("days")
        val parts = ArrayList<String>()
        parts.add(if (days == 0) "Once" else if (days == 127) "Every day" else dayNames.filterIndexed { i,_ -> days and (1 shl i) != 0 }.joinToString(", ") { it.take(3) })
        parts.add("Ringtone: " + a.optString("title","Default alarm"))
        if (a.optBoolean("snooze",false)) parts.add("Repeat after ${a.optInt("snoozeMin",5)} min, ${a.optInt("times",1)} times")
        return parts.joinToString("\n")
    }
    private fun render() {
        list.removeAllViews()
        val alarms = try { AlarmStore.all(this) } catch (e: Exception) { Diagnostics.error(this,"Alarm list",e); emptyList() }
        if (alarms.isEmpty()) { list.addView(label("No alarms set.",16,muted).apply { setPadding(dp(4),dp(12),dp(4),dp(12)) }); return }
        for (a in alarms) {
            val id = a.getInt("id")
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                background = GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = dp(16).toFloat() }
                setPadding(dp(15),dp(10),dp(15),dp(10))
            }
            val text = label(timeText(a) + "\n" + details(a),15,ink).apply {
                minHeight = dp(56); gravity = Gravity.CENTER_VERTICAL; isClickable = true; isFocusable = true
                setOnClickListener { edit(AlarmStore.get(this@AlarmListActivity,id)) }
                setOnLongClickListener { confirmDelete(id); true }
                setAccessibilityDelegate(object : View.AccessibilityDelegate() {
                    override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                        super.onInitializeAccessibilityNodeInfo(host,info)
                        info.addAction(AccessibilityNodeInfo.AccessibilityAction(deleteAction,"Delete"))
                    }
                    override fun performAccessibilityAction(host: View, action: Int, args: Bundle?): Boolean {
                        if (action != deleteAction) return super.performAccessibilityAction(host,action,args)
                        confirmDelete(id); return true
                    }
                })
            }
            row.addView(text,LinearLayout.LayoutParams(0,-2,1f))
            val on = a.optBoolean("on",true)
            val toggle = Switch(this).apply {
                isChecked = on; this.text = if (on) "On" else "Off"; setTextColor(ink); minHeight = dp(48); switchPadding = dp(8)
                contentDescription = "Alarm " + timeText(a)
                thumbTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked),intArrayOf()), intArrayOf(teal,Color.GRAY))
                trackTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked),intArrayOf()), intArrayOf(0xff8bcbbf.toInt(),0xffb7c3c7.toInt()))
            }
            toggle.setOnCheckedChangeListener { _, checked ->
                toggle.text = if (checked) "On" else "Off"
                try {
                    AlarmStore.setOn(this,id,checked)
                    if (checked) AlarmStore.get(this,id)?.let { AlarmInfo.announce(this,it) }
                } catch (e: Exception) { Diagnostics.error(this,"Alarm toggle",e) }
            }
            row.addView(toggle)
            list.addView(row,LinearLayout.LayoutParams(-1,-2).apply { bottomMargin = dp(10) })
        }
    }
    private fun confirmDelete(id: Int) {
        AlertDialog.Builder(this).setTitle("Delete alarm").setMessage("Delete this alarm?").setNegativeButton("Cancel",null)
            .setPositiveButton("Delete") { _,_ -> AlarmStore.delete(this,id); render(); Toast.makeText(this,"Alarm deleted",Toast.LENGTH_SHORT).show() }.show()
    }
    private fun spinner(description: String, items: List<String>, index: Int) = Spinner(this,Spinner.MODE_DROPDOWN).apply {
        adapter = ArrayAdapter(this@AlarmListActivity,android.R.layout.simple_spinner_item,items).apply { setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
        minimumHeight = dp(48); setSelection(index.coerceIn(0,items.size - 1)); live(this,description)
        onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?,v: View?,position: Int,id: Long) { sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_SELECTED) }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
    }
    private fun edit(existing: JSONObject?) {
        val a = if (existing != null) JSONObject(existing.toString()) else JSONObject().put("h",7).put("m",0).put("s",0).put("repeat",1).put("days",0).put("tone","").put("title","Default alarm").put("on",true).put("snooze",false).put("snoozeMin",5).put("times",3)
        editing = a
        val h24 = a.getInt("h")
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20),dp(8),dp(20),dp(8)) }
        fun add(title: String, view: View) { box.addView(label(title,14,muted)); box.addView(view) }
        val textMode = AlarmPrefs.textMode(this)
        val ampm = spinner("AM or PM",listOf("AM","PM"),if (h24 >= 12) 1 else 0)
        val getHour: () -> Int?
        val getMinute: () -> Int?
        val getSecond: () -> Int?
        if (textMode) {
            fun field(description: String, value: Int) = EditText(this).apply { hint = description; contentDescription = description; inputType = android.text.InputType.TYPE_CLASS_NUMBER; setText(value.toString()); setSelectAllOnFocus(true); minimumHeight = dp(48) }
            val hourText = field("Hour 1 to 12",if (h24 % 12 == 0) 12 else h24 % 12)
            val minuteText = field("Minute 0 to 59",a.getInt("m"))
            val secondText = field("Second 0 to 59",a.getInt("s"))
            add("Hour",hourText); add("Minute",minuteText); add("Second",secondText)
            getHour = { hourText.text.toString().trim().toIntOrNull()?.takeIf { it in 1..12 } }
            getMinute = { minuteText.text.toString().trim().toIntOrNull()?.takeIf { it in 0..59 } }
            getSecond = { secondText.text.toString().trim().toIntOrNull()?.takeIf { it in 0..59 } }
        } else {
            val hour = spinner("Hour",(1..12).map { it.toString() },(if (h24 % 12 == 0) 12 else h24 % 12) - 1)
            val minute = spinner("Minute",(0..59).map { "%02d".format(it) },a.getInt("m"))
            val second = spinner("Second",(0..59).map { "%02d".format(it) },a.getInt("s"))
            add("Hour",hour); add("Minute",minute); add("Second",second)
            getHour = { hour.selectedItemPosition + 1 }
            getMinute = { minute.selectedItemPosition }
            getSecond = { second.selectedItemPosition }
        }
        add("AM or PM",ampm)
        val tone = Button(this).apply { text = "Select Ringtone: " + a.optString("title","Default alarm"); isAllCaps = false; setOnClickListener { pickRingtone() } }
        toneButton = tone
        box.addView(tone)
        val ring = spinner("Play ringtone times",ringTimes.map { it.toString() },ringTimes.indexOf(a.optInt("repeat",1)).coerceAtLeast(0))
        add("Play ringtone times",ring)
        val days = a.optInt("days")
        val everyDay = CheckBox(this).apply { text = "Set alarm for every day"; isChecked = days == 127; box.addView(this) }
        val dayGroup = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = if (everyDay.isChecked) View.GONE else View.VISIBLE }
        val boxes = dayNames.mapIndexed { i,n -> CheckBox(this).apply { text = n; isChecked = days != 127 && days and (1 shl i) != 0; dayGroup.addView(this) } }
        box.addView(dayGroup)
        everyDay.setOnCheckedChangeListener { _, on -> dayGroup.visibility = if (on) View.GONE else View.VISIBLE }
        val snoozeBox = CheckBox(this).apply { text = "Repeat alarm after dismissing"; isChecked = a.optBoolean("snooze",false); box.addView(this) }
        val snoozeGroup = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = if (snoozeBox.isChecked) View.VISIBLE else View.GONE }
        val minutes = spinner("Repeat after minutes",snoozeMinutes.map { if (it == 1) "1 minute" else "$it minutes" },snoozeMinutes.indexOf(a.optInt("snoozeMin",5)).coerceAtLeast(0))
        val times = spinner("Repeat times",snoozeTimes.map { if (it == 1) "1 time" else "$it times" },snoozeTimes.indexOf(a.optInt("times",3)).coerceAtLeast(0))
        snoozeGroup.addView(label("Repeat after",14,muted)); snoozeGroup.addView(minutes)
        snoozeGroup.addView(label("Repeat times",14,muted)); snoozeGroup.addView(times)
        box.addView(snoozeGroup)
        snoozeBox.setOnCheckedChangeListener { _, on -> snoozeGroup.visibility = if (on) View.VISIBLE else View.GONE }
        val builder = AlertDialog.Builder(this).setTitle(if (existing == null) "Set Alarm" else "Edit Alarm").setView(ScrollView(this).apply { addView(box) })
            .setNegativeButton("Cancel",null).setPositiveButton("Save",null)
        if (existing != null) builder.setNeutralButton("Delete") { _,_ -> AlarmStore.delete(this,existing.getInt("id")); render(); Toast.makeText(this,"Alarm deleted",Toast.LENGTH_SHORT).show() }
        val dialog = builder.create()
        dialog.setOnDismissListener { toneButton = null; stopPreview() }
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val chosenHour = getHour(); val chosenMinute = getMinute(); val chosenSecond = getSecond()
            if (chosenHour == null || chosenMinute == null || chosenSecond == null) { Toast.makeText(this,"Enter hour 1 to 12, minute 0 to 59 and second 0 to 59",Toast.LENGTH_LONG).show(); return@setOnClickListener }
            a.put("h",chosenHour % 12 + if (ampm.selectedItemPosition == 1) 12 else 0).put("m",chosenMinute).put("s",chosenSecond)
                .put("repeat",ringTimes[ring.selectedItemPosition]).put("days",if (everyDay.isChecked) 127 else boxes.foldIndexed(0) { i,acc,b -> if (b.isChecked) acc or (1 shl i) else acc })
                .put("snooze",snoozeBox.isChecked).put("snoozeMin",snoozeMinutes[minutes.selectedItemPosition]).put("times",snoozeTimes[times.selectedItemPosition]).put("on",true)
            try { AlarmStore.save(this,a) } catch (e: Exception) { Diagnostics.error(this,"Alarm save",e) }
            dialog.dismiss(); render()
            AlarmInfo.announce(this,a)
        }
    }
    private fun stopPreview() {
        preview?.let { try { it.stop() } catch (_: Exception) { }; it.release() }
        preview = null; previewIndex = -1
    }
    private fun startPreview(uri: String, index: Int, done: () -> Unit) {
        stopPreview()
        try {
            val mp = MediaPlayer(); preview = mp; previewIndex = index
            mp.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            mp.setDataSource(this,if (uri.isBlank()) RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM) else Uri.parse(uri))
            mp.setOnPreparedListener { if (preview === it) it.start() }
            mp.setOnCompletionListener { if (preview === it) { stopPreview(); done() } }
            mp.setOnErrorListener { _,_,_ -> stopPreview(); done(); true }
            mp.prepareAsync()
        } catch (e: Exception) { Diagnostics.error(this,"Ringtone preview",e); stopPreview(); done() }
    }
    private fun pickRingtone() {
        val titles = ArrayList<String>(); val uris = ArrayList<String>()
        titles.add("Default alarm"); uris.add("")
        try {
            val manager = RingtoneManager(this).apply { setType(RingtoneManager.TYPE_ALL) }
            val cursor = manager.cursor
            while (cursor.moveToNext()) { titles.add(cursor.getString(RingtoneManager.TITLE_COLUMN_INDEX)); uris.add(manager.getRingtoneUri(cursor.position).toString()) }
        } catch (e: Exception) { Diagnostics.error(this,"Ringtone list",e) }
        var dialog: AlertDialog? = null
        val holder = stack().apply { setPadding(dp(12),dp(4),dp(8),dp(4)) }
        val playButtons = ArrayList<Button>()
        fun refresh() {
            playButtons.forEachIndexed { i,b ->
                val wanted = if (previewIndex == i) "Stop" else "Play"
                if (b.text.toString() != wanted) { b.text = wanted; b.contentDescription = wanted + " " + titles[i] }
            }
        }
        titles.forEachIndexed { position,title ->
            val line = row().apply { gravity = Gravity.CENTER_VERTICAL }
            line.addView(TextView(this).apply {
                text = title; textSize = 17f; setTextColor(ink); minHeight = dp(56); gravity = Gravity.CENTER_VERTICAL; isClickable = true; isFocusable = true
                setOnClickListener {
                    stopPreview()
                    editing?.put("tone",uris[position])?.put("title",title)
                    toneButton?.text = "Select Ringtone: $title"
                    dialog?.dismiss()
                }
            },LinearLayout.LayoutParams(0,-2,1f))
            val play = Button(this).apply {
                text = "Play"; contentDescription = "Play $title"; isAllCaps = false
                setOnClickListener {
                    if (previewIndex == position) stopPreview() else startPreview(uris[position],position) { refresh() }
                    refresh()
                }
            }
            playButtons.add(play)
            line.addView(play)
            holder.addView(line)
        }
        holder.addView(Button(this).apply {
            text = "Custom file"; isAllCaps = false
            setOnClickListener {
                stopPreview(); dialog?.dismiss()
                startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("audio/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION),903)
            }
        })
        dialog = AlertDialog.Builder(this).setTitle("Select Ringtone").setView(ScrollView(this).apply { addView(holder) }).setNegativeButton("Cancel",null).create()
        dialog.setOnDismissListener { stopPreview() }
        dialog.show()
    }
    override fun onActivityResult(req: Int, result: Int, data: Intent?) {
        super.onActivityResult(req,result,data)
        if (req == 903 && result == RESULT_OK) data?.data?.let { uri ->
            try { contentResolver.takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (e: Exception) { Diagnostics.error(this,"Ringtone permission",e) }
            val title = "Custom " + (uri.lastPathSegment?.substringAfterLast('/') ?: "file")
            editing?.put("tone",uri.toString())?.put("title",title)
            toneButton?.text = "Select Ringtone: $title"
        }
    }
}
