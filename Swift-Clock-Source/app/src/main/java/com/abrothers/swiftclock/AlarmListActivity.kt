@file:Suppress("DEPRECATION")
package com.abrothers.swiftclock
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.*
import org.json.JSONObject
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
class AlarmListActivity : Activity() {
    private lateinit var column: LinearLayout
    private lateinit var list: LinearLayout
    private val ink = Color.rgb(20, 40, 55)
    private val muted = Color.rgb(74, 94, 108)
    private val teal = Color.rgb(0, 100, 91)
    private val bg = Color.rgb(237, 244, 246)
    private val hero = Color.rgb(18, 42, 53)
    private val deleteAction = 0x7f0f0001
    private val dayNames = listOf("Sunday","Monday","Tuesday","Wednesday","Thursday","Friday","Saturday")
    private val snoozeMinutes = listOf(1,2,3,5,10,15,20,30)
    private val snoozeTimes = listOf(1,2,3,5,10)
    private val ringTimes = listOf(1,2,3,4,5,10)
    private var editing: JSONObject? = null
    private var toneButton: Button? = null
    private var preview: MediaPlayer? = null
    private var previewIndex = -1
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        volumeControlStream = android.media.AudioManager.STREAM_ALARM
        var edgeToEdge = false
        try {
            window.statusBarColor = hero
            window.navigationBarColor = bg
            if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
            if (Build.VERSION.SDK_INT >= 30) { window.setDecorFitsSystemWindows(false); edgeToEdge = true }
            else window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        } catch (e: RuntimeException) { Diagnostics.error(this,"System bar setup unavailable",e) }
        catch (e: LinkageError) { Diagnostics.error(this,"System bar API unavailable",e) }
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(bg) }
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(18),dp(12),dp(18),dp(12)); setBackgroundColor(hero) }
        header.addView(label("Alarms",23,Color.WHITE,true))
        root.addView(header)
        val scroll = ScrollView(this).apply { isFillViewport = true }
        root.addView(scroll,LinearLayout.LayoutParams(-1,0,1f))
        column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14),dp(14),dp(14),dp(18)) }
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
        column.addView(button("Set Alarm") { edit(null) })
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
                    if (checked) AlarmStore.get(this,id)?.let { Toast.makeText(this,"Alarm set for "+AlarmStore.next(it,ZonedDateTime.now()).format(DateTimeFormatter.ofPattern("EEEE h:mm:ss a",Locale.US)),Toast.LENGTH_LONG).show() }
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
        minimumHeight = dp(48); contentDescription = description; setSelection(index.coerceIn(0,items.size - 1))
    }
    private fun edit(existing: JSONObject?) {
        val a = if (existing != null) JSONObject(existing.toString()) else JSONObject().put("h",7).put("m",0).put("s",0).put("repeat",1).put("days",0).put("tone","").put("title","Default alarm").put("on",true).put("snooze",false).put("snoozeMin",5).put("times",3)
        editing = a
        val h24 = a.getInt("h")
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20),dp(8),dp(20),dp(8)) }
        fun add(title: String, view: View) { box.addView(label(title,14,muted)); box.addView(view) }
        val hour = spinner("Hour",(1..12).map { it.toString() },(if (h24 % 12 == 0) 12 else h24 % 12) - 1)
        val minute = spinner("Minute",(0..59).map { "%02d".format(it) },a.getInt("m"))
        val second = spinner("Second",(0..59).map { "%02d".format(it) },a.getInt("s"))
        val ampm = spinner("AM or PM",listOf("AM","PM"),if (h24 >= 12) 1 else 0)
        add("Hour",hour); add("Minute",minute); add("Second",second); add("AM or PM",ampm)
        val tone = Button(this).apply { text = "Select Ringtone: " + a.optString("title","Default alarm"); isAllCaps = false; setOnClickListener { pickRingtone() } }
        toneButton = tone
        box.addView(tone)
        val ring = spinner("Play ringtone times",ringTimes.map { it.toString() },ringTimes.indexOf(a.optInt("repeat",1)).coerceAtLeast(0))
        add("Play ringtone times",ring)
        val days = a.optInt("days")
        val boxes = dayNames.mapIndexed { i,n -> CheckBox(this).apply { text = n; isChecked = days and (1 shl i) != 0; box.addView(this) } }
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
            a.put("h",(hour.selectedItemPosition + 1) % 12 + if (ampm.selectedItemPosition == 1) 12 else 0).put("m",minute.selectedItemPosition).put("s",second.selectedItemPosition)
                .put("repeat",ringTimes[ring.selectedItemPosition]).put("days",boxes.foldIndexed(0) { i,acc,b -> if (b.isChecked) acc or (1 shl i) else acc })
                .put("snooze",snoozeBox.isChecked).put("snoozeMin",snoozeMinutes[minutes.selectedItemPosition]).put("times",snoozeTimes[times.selectedItemPosition]).put("on",true)
            try { AlarmStore.save(this,a) } catch (e: Exception) { Diagnostics.error(this,"Alarm save",e) }
            dialog.dismiss(); render()
            Toast.makeText(this,"Alarm set for "+AlarmStore.next(a,ZonedDateTime.now()).format(DateTimeFormatter.ofPattern("EEEE h:mm:ss a",Locale.US)),Toast.LENGTH_LONG).show()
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
        val listView = ListView(this)
        listView.adapter = object : BaseAdapter() {
            override fun getCount() = titles.size + 1
            override fun getItem(position: Int): Any = position
            override fun getItemId(position: Int) = position.toLong()
            override fun getView(position: Int, convert: View?, parent: ViewGroup?): View {
                val adapter = this
                val row = LinearLayout(this@AlarmListActivity).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(16),0,dp(8),0) }
                val custom = position >= titles.size
                val name = TextView(this@AlarmListActivity).apply {
                    text = if (custom) "Custom file" else titles[position]; textSize = 17f; setTextColor(ink); minHeight = dp(56); gravity = Gravity.CENTER_VERTICAL
                    isClickable = true; isFocusable = true
                    setOnClickListener {
                        stopPreview()
                        val a = editing
                        if (custom) {
                            dialog?.dismiss()
                            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("audio/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION),903)
                        } else {
                            a?.put("tone",uris[position])?.put("title",titles[position])
                            toneButton?.text = "Select Ringtone: " + titles[position]
                            dialog?.dismiss()
                        }
                    }
                }
                row.addView(name,LinearLayout.LayoutParams(0,-2,1f))
                if (!custom) {
                    val playing = previewIndex == position
                    row.addView(Button(this@AlarmListActivity).apply {
                        text = if (playing) "Stop" else "Play"; isAllCaps = false
                        contentDescription = (if (playing) "Stop " else "Play ") + titles[position]
                        setOnClickListener {
                            if (previewIndex == position) { stopPreview(); adapter.notifyDataSetChanged() }
                            else { startPreview(uris[position],position) { adapter.notifyDataSetChanged() }; adapter.notifyDataSetChanged() }
                        }
                    })
                }
                return row
            }
        }
        dialog = AlertDialog.Builder(this).setTitle("Select Ringtone").setView(listView).setNegativeButton("Cancel",null).create()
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
    private fun dp(value: Int) = (value * resources.displayMetrics.density + .5f).toInt()
    private fun label(value: String, size: Int, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = value; textSize = size.toFloat(); setTextColor(color); if (bold) typeface = Typeface.DEFAULT_BOLD
    }
    private fun button(value: String, action: () -> Unit) = Button(this).apply {
        text = value; isAllCaps = false; gravity = Gravity.START or Gravity.CENTER_VERTICAL; textSize = 15f; minHeight = dp(48)
        setTextColor(ColorStateList(arrayOf(intArrayOf(-android.R.attr.state_enabled),intArrayOf()),intArrayOf(0xff596971.toInt(),teal)))
        backgroundTintList = ColorStateList.valueOf(0xffe3f2ef.toInt()); setOnClickListener { action() }
    }
}
