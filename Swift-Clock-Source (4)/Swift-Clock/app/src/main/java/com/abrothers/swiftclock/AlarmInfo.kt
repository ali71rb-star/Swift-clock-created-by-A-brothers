package com.abrothers.swiftclock
import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.widget.Toast
import org.json.JSONObject
import java.time.Duration
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
internal object Speaker {
    private var engine: TextToSpeech? = null
    fun say(c: Context, text: String) {
        try {
            engine?.shutdown(); engine = null
            val holder = arrayOfNulls<TextToSpeech>(1)
            val created = TextToSpeech(c.applicationContext) { status ->
                val tts = holder[0]
                if (tts == null || status != TextToSpeech.SUCCESS) { tts?.shutdown(); return@TextToSpeech }
                tts.language = Locale.US
                tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(id: String?) {}
                    override fun onDone(id: String?) { tts.shutdown(); if (engine === tts) engine = null }
                    override fun onError(id: String?) { tts.shutdown(); if (engine === tts) engine = null }
                })
                tts.speak(text,TextToSpeech.QUEUE_FLUSH,null,"alarm-info")
            }
            holder[0] = created
            engine = created
        } catch (e: Exception) { Diagnostics.error(c,"Alarm announcement speech",e) }
    }
}
internal object AlarmInfo {
    private val fullDate = DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy",Locale.US)
    private val shortDate = DateTimeFormatter.ofPattern("EEEE, d MMMM",Locale.US)
    private val timeText = DateTimeFormatter.ofPattern("h:mm:ss a",Locale.US)
    private fun unit(n: Long, name: String) = if (n == 1L) "1 $name" else "$n ${name}s"
    private fun span(d: Duration): String {
        val total = d.seconds.coerceAtLeast(0L)
        val parts = ArrayList<String>()
        if (total / 86400 > 0) parts.add(unit(total / 86400,"day"))
        if (total % 86400 / 3600 > 0) parts.add(unit(total % 86400 / 3600,"hour"))
        if (total % 3600 / 60 > 0) parts.add(unit(total % 3600 / 60,"minute"))
        if (total % 60 > 0 || parts.isEmpty()) parts.add(unit(total % 60,"second"))
        return if (parts.size == 1) parts[0] else parts.dropLast(1).joinToString(", ") + " and " + parts.last()
    }
    fun describe(a: JSONObject): Pair<String,String> {
        val now = ZonedDateTime.now()
        val target = AlarmStore.next(a,now)
        val remaining = span(Duration.between(now,target))
        val clock = target.format(timeText)
        if (a.optInt("days") == 127) { val text = "Alarm set for every day at $clock. It will ring in $remaining."; return text to text }
        val shown = "Alarm set for ${target.format(fullDate)} at $clock. It will ring in $remaining."
        val spoken = "Alarm set for ${target.format(if (target.year != now.year) fullDate else shortDate)} at $clock. It will ring in $remaining."
        return shown to spoken
    }
    fun announce(c: Context, a: JSONObject) {
        val (shown, spoken) = describe(a)
        Toast.makeText(c,shown,Toast.LENGTH_LONG).show()
        Speaker.say(c,spoken)
    }
}
