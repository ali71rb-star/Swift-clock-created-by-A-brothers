package com.abrothers.swiftclock
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
internal object ClockCore {
    val male=listOf("ahmad","bilal","omar")
    val female=listOf("sara","amina","maryam")
    val urduMale=listOf("noor","saim")
    val urduFemale=listOf("ayesha","mahanoor")
    val urdu=urduMale+urduFemale
    val voices=male+female+urdu
    val zeroVoices=setOf("ahmad")
    fun slot(hour:Int,minute:Int,interval:Int)=(hour*60+minute)%interval==0
    val intervals = listOf(10, 15, 30, 60)
    val bells = listOf("Beep" to "beep", "Church Bell" to "church", "Cuckoo" to "cuckoo", "Magic Chime" to "magic", "Tick" to "tick", "Ting" to "ting", "Westminster Chimes" to "westminster")
    fun allowed(second: Int, start: Int, end: Int): Boolean = when {
        start == end -> true
        start < end -> second >= start && second < end
        else -> second >= start || second < end
    }
    fun validWindow(scheduled: Boolean, start: Int, end: Int, interval: Int): Boolean {
        return !scheduled || (0 until 86400 step interval * 60).any { allowed(it, start, end) }
    }
    fun next(now: Instant, zone: ZoneId, interval: Int, scheduled: Boolean, start: Int, end: Int): ZonedDateTime? {
        if (!validWindow(scheduled, start, end, interval)) return null
        var next = now.atZone(zone).truncatedTo(ChronoUnit.MINUTES).plusMinutes(1)
        repeat(60 * 24 * 4) {
            if (next.minute % interval == 0 && (!scheduled || allowed(next.toLocalTime().toSecondOfDay(), start, end))) return next
            next = next.plusMinutes(1)
        }
        return null
    }
    fun nextUnmuted(now:Instant, zone:ZoneId, interval:Int, mask:Int):ZonedDateTime? {
        if(mask and 0xffffff == 0xffffff)return null
        var slot=now.atZone(zone).truncatedTo(ChronoUnit.MINUTES).plusMinutes(1)
        repeat(60*24*4){ if(slot(slot.hour,slot.minute,interval) && mask and (1 shl slot.hour)==0)return slot;slot=slot.plusMinutes(1) }
        return null
    }
    fun hour12(hour: Int): Int = (hour + 11) % 12 + 1
    fun timeInput(hour: Int?, minute: Int?, second: Int?, pm: Boolean): Int? {
        if (hour !in 1..12 || minute !in 0..59 || second !in 0..59) return null
        return (hour!! % 12 + if (pm) 12 else 0) * 3600 + minute!! * 60 + second!!
    }
    fun clips(hour: Int, minute: Int, format24: Boolean, voice: String, bell: String? = null): List<String> = buildList {
        if (bell != null) add("bells/$bell.ogg")
        if(voice in urdu){
            if(minute==0){add("$voice/$hour.ogg");return@buildList}
            add("$voice/h$hour.ogg")
            add("$voice/m$minute.ogg")
            return@buildList
        }
        fun segment(name: String) { add("$voice/$name.ogg") }
        segment("the_time_is")
        segment((if (format24) hour else hour12(hour)).toString())
        if (minute == 0) segment("oclock") else {
            if (minute < 10) segment(if (voice in zeroVoices) "0" else "oh")
            segment(minute.toString())
        }
        if (!format24) segment(if (hour < 12) "am" else "pm")
    }
}
