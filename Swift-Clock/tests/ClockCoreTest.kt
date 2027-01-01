package com.abrothers.swiftclock
import java.time.Instant
import java.time.ZoneId
import java.io.File
fun main(args: Array<String>) {
    val utc = ZoneId.of("UTC")
    fun instant(stamp: String) = Instant.parse(stamp)
    fun next(now: String, n: Int, active: Boolean = false, s: Int = 0, e: Int = 0, zone: ZoneId = utc) =
        ClockCore.next(instant(now), zone, n, active, s, e)?.toInstant()?.toString()
    check(next("2026-11-19T01:01:02Z", 10) == "2026-11-19T01:10:00Z")
    check(next("2026-11-19T01:14:59.980Z", 15) == "2026-11-19T01:15:00Z")
    check(next("2026-11-19T01:15:00Z", 30) == "2026-11-19T01:30:00Z")
    check(next("2026-11-19T01:59:59Z", 60) == "2026-11-19T02:00:00Z")
    check(next("2026-11-19T07:59:59Z", 15, true, 8*3600+1, 9*3600) == "2026-11-19T08:15:00Z")
    check(next("2026-11-19T08:59:59Z", 15, true, 8*3600, 9*3600) == "2026-11-20T08:00:00Z")
    check(next("2026-11-19T23:59:59Z", 15, true, 22*3600, 6*3600) == "2026-11-20T00:00:00Z")
    check(next("2026-11-19T05:59:59Z", 15, true, 22*3600, 6*3600) == "2026-11-19T22:00:00Z")
    check(next("2026-11-19T07:30:00Z", 60, true, 8*3600+1, 8*3600+59) == null)
    check(next("2026-11-19T07:59:59Z", 60, true, 5*3600, 5*3600) == "2026-11-19T08:00:00Z")
    check(next("2026-03-08T06:59:00Z",60,true,2*3600,3*3600,ZoneId.of("America/New_York")) == "2026-03-09T06:00:00Z")
    check(next("2026-11-01T05:59:00Z", 60, false, zone=ZoneId.of("America/New_York")) == "2026-11-01T06:00:00Z")
    check(next("2026-11-19T07:30:00Z", 60, zone=ZoneId.of("Asia/Kathmandu")) == "2026-11-19T08:15:00Z")
    check(ClockCore.timeInput(12,0,0,false) == 0)
    check(ClockCore.timeInput(12,0,0,true) == 43200)
    check(ClockCore.timeInput(1,15,31,true) == 47731)
    check(ClockCore.timeInput(0,0,0,true) == null)
    check(ClockCore.timeInput(1,60,0,true) == null)
    check(ClockCore.timeInput(1,0,null,true) == null)
    check(ClockCore.clips(13,0,false,"ahmad") == listOf("ahmad/the_time_is.ogg","ahmad/1.ogg","ahmad/oclock.ogg","ahmad/pm.ogg"))
    check(ClockCore.clips(0,0,true,"sara","temple") == listOf("bells/temple.ogg","sara/the_time_is.ogg","sara/0.ogg","sara/oclock.ogg"))
    check(ClockCore.clips(13,20,true,"sara") == listOf("sara/the_time_is.ogg","sara/13.ogg","sara/20.ogg"))
    check(ClockCore.clips(0,30,true,"ahmad") == listOf("ahmad/the_time_is.ogg","ahmad/0.ogg","ahmad/30.ogg"))
    check(ClockCore.clips(0,5,false,"sara") == listOf("sara/the_time_is.ogg","sara/12.ogg","sara/oh.ogg","sara/5.ogg","sara/am.ogg"))
    check(ClockCore.clips(5,5,true,"bilal") == listOf("bilal/the_time_is.ogg","bilal/5.ogg","bilal/oh.ogg","bilal/5.ogg"))
    check(ClockCore.clips(7,0,false,"ayesha") == listOf("ayesha/7.ogg"))
    check(ClockCore.clips(7,19,false,"ayesha") == listOf("ayesha/h7.ogg","ayesha/m19.ogg"))
    check(ClockCore.clips(7,0,false,"noor") == listOf("noor/7.ogg"))
    check(ClockCore.clips(16,5,true,"mahanoor") == listOf("mahanoor/h16.ogg","mahanoor/m5.ogg"))
    val root = File(args.first())
    var combos = 0
    for (voice in ClockCore.voices) for (format in listOf(true,false)) for (h in 0..23) for (m in 0..59) for (bell in listOf(null) + ClockCore.bells.map { it.second }) {
        combos++
        ClockCore.clips(h,m,format,voice,bell).forEach { check(File(root,it).isFile) { "Missing $it" } }
    }
    println("PASS: interval alignment, midnight/DST windows, AM/PM validation, and assets for $combos combinations")
}
