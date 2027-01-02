package com.abrothers.swiftclock
import android.content.Context
internal object HomeMenu {
    class Item(val id: String, val label: String, val target: Class<*>)
    val items = listOf(
        Item("clock","Talking Clock",TalkingClockActivity::class.java),
        Item("alarm","Alarms",AlarmListActivity::class.java),
        Item("battery","Talking Battery",BatteryActivity::class.java),
        Item("settings","Settings",SettingsActivity::class.java)
    )
    private fun prefs(c: Context) = c.getSharedPreferences("home",0)
    fun order(c: Context): List<Item> {
        val known = items.associateBy { it.id }
        val list = (prefs(c).getString("order","") ?: "").split(",").mapNotNull { known[it] }.distinct().toMutableList()
        items.filter { it !in list }.forEach { list += it }
        return list
    }
    fun hidden(c: Context, id: String) = id != "settings" && prefs(c).getBoolean("hide_$id",false)
    fun setHidden(c: Context, id: String, hide: Boolean) { prefs(c).edit().putBoolean("hide_$id",hide).apply() }
    fun visible(c: Context): List<Item> = order(c).filter { !hidden(c,it.id) && (it.id != "alarm" || AlarmPrefs.enabled(c)) }
    fun move(c: Context, id: String, delta: Int) {
        val shown = visible(c).map { it.id }
        val at = shown.indexOf(id)
        val other = shown.getOrNull(at + delta) ?: return
        val all = order(c).map { it.id }.toMutableList()
        val a = all.indexOf(id)
        val b = all.indexOf(other)
        all[a] = other; all[b] = id
        prefs(c).edit().putString("order",all.joinToString(",")).apply()
    }
}
